package com.meuorcamento.conversa;

import com.google.gson.*;
import com.meuorcamento.integracao.WhatsAppMidia;

import java.sql.*;
import java.time.*;
import java.util.*;

public class ServicoConversa {
    private final InterpretadorConversa interpretador;
    private final ExecutorAcoes executor = new ExecutorAcoes();
    private final Gson gson = new Gson();

    private record Estado(String historico, String pendente) {}

    private record Pendente(List<Acao> acoes, String contexto, Instant criadaEm) {}

    public ServicoConversa() {
        this(new InterpretadorConversa());
    }

    public ServicoConversa(InterpretadorConversa interpretador) {
        this.interpretador = interpretador;
    }

    public String processar(FilaConversa.Trabalho trabalho, String token) throws Exception {
        if (trabalho.resposta() != null)
            return trabalho.resposta(); // reenviar recibo, nunca executar de novo
        ContextoFinanceiro contexto;
        Estado estado;
        try (Connection c = FilaConversa.conectar()) {
            contexto = ContextoFinanceiro.carregar(c);
            estado = lerEstado(c, trabalho.remetente());
        }
        String texto = trabalho.texto();
        Acao.Decisao decisao;
        if (!Set.of("text", "audio").contains(trabalho.tipo())) {
            return concluirSemAcao(
                    trabalho,
                    "Por enquanto entendo texto e mensagens de voz. Pode escrever ou enviar um"
                            + " áudio?",
                    estado,
                    texto);
        }
        if (texto.length() > 12000)
            return concluirSemAcao(
                    trabalho,
                    "Envie uma mensagem mais curta, com até 12 mil caracteres.",
                    estado,
                    "");
        WhatsAppMidia.Audio audio = null;
        if (trabalho.tipo().equals("audio")) {
            try {
                audio = new WhatsAppMidia().baixarAudio(trabalho.midiaId(), token);
            } catch (WhatsAppMidia.AudioInvalidoException e) {
                return concluirSemAcao(trabalho, e.getMessage(), estado, "[?udio n?o processado]");
            }
        }
        try {
            decisao =
                    interpretador.interpretar(
                            texto,
                            audio == null ? null : audio.bytes(),
                            audio == null ? null : audio.mime(),
                            contexto,
                            estado.historico(),
                            estado.pendente() != null);
        } catch (IllegalArgumentException e) {
            return concluirSemAcao(trabalho, e.getMessage(), estado, texto);
        }
        String ouvido = decisao.transcricao() == null ? texto : decisao.transcricao();
        if (decisao.precisaEsclarecer())
            return concluirSemAcao(trabalho, decisao.pergunta(), estado, ouvido);

        try (Connection c = FilaConversa.conectar()) {
            c.setAutoCommit(false);
            try {
                // Serializa mudanças entre os dois números da família e entre instâncias durante
                // deploy.
                try (Statement s = c.createStatement()) {
                    s.execute("SELECT pg_advisory_xact_lock(7649201)");
                }
                try (PreparedStatement s =
                        c.prepareStatement(
                                "SELECT resposta FROM conversa_fila WHERE message_id=? FOR"
                                        + " UPDATE")) {
                    s.setString(1, trabalho.id());
                    try (ResultSet r = s.executeQuery()) {
                        if (!r.next()) throw new SQLException("Mensagem não encontrada na fila.");
                        if (r.getString(1) != null) {
                            String pronta = r.getString(1);
                            c.rollback();
                            return pronta;
                        }
                    }
                }
                ContextoFinanceiro atual = ContextoFinanceiro.carregar(c);
                Estado atualEstado = lerEstado(c, trabalho.remetente());
                List<Acao> acoes = decisao.acoes();
                String resposta;
                String pendente = null;
                boolean consulta =
                        acoes.stream()
                                .allMatch(a ->
                                        Set.of(
                                                        Acao.Tipo.MENU,
                                                        Acao.Tipo.SALDO,
                                                        Acao.Tipo.RESUMO,
                                                        Acao.Tipo.GASTOS,
                                                        Acao.Tipo.CATEGORIAS,
                                                        Acao.Tipo.PLANEJAMENTOS,
                                                        Acao.Tipo.RESPOSTA)
                                                .contains(a.tipo()));
                if (acoes.getFirst().tipo() == Acao.Tipo.CANCELAR) {
                    resposta = "Pedido pendente cancelado. Nenhum registro foi excluído.";
                } else if (acoes.getFirst().tipo() == Acao.Tipo.CONFIRMAR) {
                    ExecutorAcoes.exigir(
                            atualEstado.pendente() != null,
                            "Não há uma operação pendente. O que você deseja fazer?");
                    Pendente p = lerPendente(atualEstado.pendente());
                    ExecutorAcoes.exigir(
                            p.criadaEm().isAfter(Instant.now().minus(Duration.ofMinutes(15))),
                            "A confirmação expirou. Envie o pedido novamente para conferir os dados"
                                    + " atuais.");
                    ExecutorAcoes.exigir(
                            p.contexto().equals(gson.toJson(atual)),
                            "Os dados mudaram desde a pergunta. Envie o pedido novamente para"
                                    + " conferir antes de confirmar.");
                    resposta = executarTodas(c, p.acoes(), null);
                } else {
                    if (!consulta)
                        ExecutorAcoes.exigir(
                                gson.toJson(contexto).equals(gson.toJson(atual)),
                                "O orçamento foi atualizado enquanto eu interpretava. Envie o"
                                        + " pedido novamente para usar os dados atuais.");
                    if (acoes.stream().anyMatch(Acao::exigeConfirmacao)) {
                        resposta = executor.descreverConfirmacao(atual, acoes);
                        JsonObject p = new JsonObject();
                        p.add("acoes", gson.toJsonTree(acoes));
                        p.addProperty("contexto", gson.toJson(atual));
                        p.addProperty("criadaEm", Instant.now().toString());
                        pendente = p.toString();
                    } else {
                        resposta = executarTodas(c, acoes, decisao.resposta());
                        // Consultar saldo/menu não confirma nem descarta silenciosamente uma
                        // exclusão pendente.
                        if (consulta) pendente = atualEstado.pendente();
                    }
                }
                guardarEstado(
                        c,
                        trabalho.remetente(),
                        historico(estado.historico(), ouvido, resposta),
                        pendente);
                FilaConversa.gravarResposta(c, trabalho.id(), resposta);
                c.commit();
                return resposta;
            } catch (Exception e) {
                c.rollback();
                if (e instanceof IllegalArgumentException)
                    return concluirSemAcao(trabalho, e.getMessage(), estado, ouvido);
                throw e;
            }
        }
    }

    private String executarTodas(Connection c, List<Acao> acoes, String respostaIa)
            throws SQLException {
        List<String> recibos = new ArrayList<>();
        for (Acao a : acoes) recibos.add(executor.executar(c, a, respostaIa));
        boolean alterou =
                acoes.stream()
                        .anyMatch(a ->
                                Set.of(
                                                Acao.Tipo.GASTO,
                                                Acao.Tipo.EDITAR_GASTO,
                                                Acao.Tipo.EXCLUIR_GASTO,
                                                Acao.Tipo.PLANEJAR,
                                                Acao.Tipo.EDITAR_PLANEJAMENTO,
                                                Acao.Tipo.FINALIZAR,
                                                Acao.Tipo.ORCAMENTO,
                                                Acao.Tipo.NOVO_MES)
                                        .contains(a.tipo()));
        if (alterou) {
            ContextoFinanceiro novo = ContextoFinanceiro.carregar(c);
            recibos.add(
                    "Saldo real: R$ "
                            + ContextoFinanceiro.dinheiro(
                                    novo.orcamento().subtract(novo.totalGastos()))
                            + "\nSaldo projetado: R$ "
                            + ContextoFinanceiro.dinheiro(
                                    novo.orcamento()
                                            .subtract(novo.totalGastos())
                                            .subtract(novo.totalPlanejado())));
        }
        return String.join("\n\n", recibos);
    }

    private String concluirSemAcao(
            FilaConversa.Trabalho t, String resposta, Estado estado, String texto)
            throws SQLException {
        try (Connection c = FilaConversa.conectar()) {
            c.setAutoCommit(false);
            try {
                guardarEstado(
                        c, t.remetente(), historico(estado.historico(), texto, resposta), null);
                FilaConversa.gravarResposta(c, t.id(), resposta);
                c.commit();
                return resposta;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public void registrarFalha(FilaConversa.Trabalho t) throws SQLException {
        try (Connection c = FilaConversa.conectar();
                PreparedStatement s =
                        c.prepareStatement(
                                "UPDATE conversa_fila SET resposta=?,estado='respondendo' WHERE"
                                        + " message_id=? AND resposta IS NULL")) {
            // Um commit pode ter sido concluído mesmo se a conexão caiu ao receber a confirmação.
            // Nesse caso, nunca substituir o recibo já gravado por uma mensagem de falha.
            s.setString(
                    1,
                    "⚠️ Não consegui interpretar seu pedido agora. Nenhuma nova ação foi"
                            + " confirmada. Consulte 'gastos' ou 'resumo' antes de reenviar; você"
                            + " também pode tentar escrever o pedido.");
            s.setString(2, t.id());
            s.executeUpdate();
        }
    }

    private Estado lerEstado(Connection c, String remetente) throws SQLException {
        try (PreparedStatement s =
                c.prepareStatement(
                        "SELECT historico,pendente FROM conversa_estado WHERE remetente=? AND"
                                + " atualizada_em > now()-interval '1 day'")) {
            s.setString(1, remetente);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) return new Estado(r.getString(1), r.getString(2));
            }
        }
        return new Estado("[]", null);
    }

    private void guardarEstado(Connection c, String remetente, String historico, String pendente)
            throws SQLException {
        try (PreparedStatement s =
                c.prepareStatement(
                        """
                        INSERT INTO conversa_estado(remetente,historico,pendente) VALUES(?,?,?)
                        ON CONFLICT(remetente) DO UPDATE SET historico=excluded.historico,pendente=excluded.pendente,atualizada_em=now()
                        """)) {
            s.setString(1, remetente);
            s.setString(2, historico);
            s.setString(3, pendente);
            s.executeUpdate();
        }
    }

    private String historico(String anterior, String usuario, String resposta) {
        JsonArray h = JsonParser.parseString(anterior).getAsJsonArray();
        JsonObject u = new JsonObject();
        u.addProperty(
                "usuario",
                usuario == null ? "" : usuario.substring(0, Math.min(usuario.length(), 12000)));
        u.addProperty(
                "respostaDoSistema", resposta.substring(0, Math.min(resposta.length(), 4000)));
        h.add(u);
        while (h.size() > 6) h.remove(0);
        return h.toString();
    }

    private Pendente lerPendente(String json) {
        JsonObject p = JsonParser.parseString(json).getAsJsonObject();
        List<Acao> acoes = Arrays.asList(gson.fromJson(p.get("acoes"), Acao[].class));
        return new Pendente(
                acoes,
                p.get("contexto").getAsString(),
                Instant.parse(p.get("criadaEm").getAsString()));
    }
}
