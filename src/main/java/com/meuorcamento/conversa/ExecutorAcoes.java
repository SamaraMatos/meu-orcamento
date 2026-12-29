package com.meuorcamento.conversa;

import static com.meuorcamento.conversa.ContextoFinanceiro.dinheiro;

import com.meuorcamento.webhook.WebhookServidor;

import java.math.BigDecimal;
import java.sql.*;
import java.time.YearMonth;
import java.util.*;

/** Lista fechada de operações. Nenhum SQL, comando ou categoria arbitrária vem do modelo. */
public class ExecutorAcoes {
    public String executar(Connection c, Acao acao, String respostaIa) throws SQLException {
        acao.validarFormato();
        ContextoFinanceiro ctx = ContextoFinanceiro.carregar(c);
        return switch (acao.tipo()) {
            case MENU -> WebhookServidor.obterMenu();
            case SALDO ->
                    "Saldo real: R$ "
                            + dinheiro(ctx.orcamento().subtract(ctx.totalGastos()))
                            + "\nSaldo projetado: R$ "
                            + dinheiro(
                                    ctx.orcamento()
                                            .subtract(ctx.totalGastos())
                                            .subtract(ctx.totalPlanejado()));
            case RESUMO -> ctx.resumo();
            case GASTOS -> ctx.listarGastos();
            case CATEGORIAS -> ctx.listarCategorias();
            case PLANEJAMENTOS -> ctx.listarPlanejamentos();
            case RESPOSTA -> respostaIa;
            case GASTO -> {
                exigir(acao.descricao() != null, "O que você comprou?");
                exigir(acao.valor() != null, "Quanto você gastou?");
                int categoria = acao.categoriaId() == null ? ctx.outros() : acao.categoriaId();
                validarCategoria(ctx, categoria);
                int id =
                        inserir(
                                c,
                                "INSERT INTO gastos(descricao,valor,categoria_id) VALUES(?,?,?)"
                                        + " RETURNING id",
                                acao.descricao(),
                                acao.valor(),
                                categoria);
                yield "✅ Gasto registrado! ID: "
                        + id
                        + "\n"
                        + acao.descricao()
                        + " — R$ "
                        + dinheiro(acao.valor())
                        + "\nCategoria: "
                        + ctx.categoria(categoria);
            }
            case EDITAR_GASTO -> {
                var antigo = gasto(ctx, acao.id());
                String descricao = acao.descricao() == null ? antigo.descricao() : acao.descricao();
                BigDecimal valor = acao.valor() == null ? antigo.valor() : acao.valor();
                int categoria =
                        acao.categoriaId() == null ? antigo.categoriaId() : acao.categoriaId();
                validarCategoria(ctx, categoria);
                alterar(
                        c,
                        "UPDATE gastos SET descricao=?,valor=?,categoria_id=? WHERE id=?",
                        descricao,
                        valor,
                        categoria,
                        antigo.id());
                yield "✅ Gasto atualizado! ID: "
                        + antigo.id()
                        + "\n"
                        + descricao
                        + " — R$ "
                        + dinheiro(valor)
                        + "\nCategoria: "
                        + ctx.categoria(categoria);
            }
            case EXCLUIR_GASTO -> {
                var antigo = gasto(ctx, acao.id());
                alterar(c, "DELETE FROM gastos WHERE id=?", antigo.id());
                yield "✅ Gasto excluído: ID "
                        + antigo.id()
                        + " — "
                        + antigo.descricao()
                        + " — R$ "
                        + dinheiro(antigo.valor());
            }
            case PLANEJAR -> {
                exigir(acao.descricao() != null, "O que você quer planejar?");
                exigir(acao.valor() != null, "Qual o valor estimado desse planejamento?");
                int id =
                        inserir(
                                c,
                                "INSERT INTO planejamentos(descricao,valor_estimado,status)"
                                        + " VALUES(?,?,'ativo') RETURNING id",
                                acao.descricao(),
                                acao.valor());
                yield "✅ Planejamento criado! ID: "
                        + id
                        + " — "
                        + acao.descricao()
                        + " — R$ "
                        + dinheiro(acao.valor())
                        + "\nÉ uma previsão, não um gasto realizado.";
            }
            case EDITAR_PLANEJAMENTO -> {
                var antigo = planejamento(ctx, acao.id());
                String descricao = acao.descricao() == null ? antigo.descricao() : acao.descricao();
                BigDecimal valor = acao.valor() == null ? antigo.valor() : acao.valor();
                alterar(
                        c,
                        "UPDATE planejamentos SET descricao=?,valor_estimado=? WHERE id=? AND"
                                + " status='ativo'",
                        descricao,
                        valor,
                        antigo.id());
                yield "✅ Planejamento atualizado! ID: "
                        + antigo.id()
                        + " — "
                        + descricao
                        + " — R$ "
                        + dinheiro(valor);
            }
            case FINALIZAR -> {
                var antigo = planejamento(ctx, acao.id());
                alterar(
                        c,
                        "UPDATE planejamentos SET status='encerrado' WHERE id=? AND status='ativo'",
                        antigo.id());
                yield "✅ Planejamento finalizado: "
                        + antigo.descricao()
                        + ". Nenhum gasto foi criado; o saldo real não mudou.";
            }
            case ORCAMENTO -> {
                exigir(acao.valor() != null, "Qual orçamento mensal você quer definir?");
                alterar(
                        c,
                        "INSERT INTO orcamento(id,valor) VALUES(1,?) ON CONFLICT(id) DO UPDATE SET"
                                + " valor=excluded.valor",
                        acao.valor());
                yield "✅ Orçamento definido: R$ " + dinheiro(acao.valor());
            }
            case NOVA_CATEGORIA -> {
                exigir(acao.nome() != null, "Qual o nome da nova categoria?");
                exigir(
                        ctx.categorias().stream()
                                .noneMatch(k -> k.nome().equalsIgnoreCase(acao.nome())),
                        "Essa categoria já existe.");
                int id =
                        inserir(
                                c,
                                "INSERT INTO categorias(nome) VALUES(?) RETURNING id",
                                acao.nome());
                yield "✅ Categoria criada: " + id + " — " + acao.nome();
            }
            case EDITAR_CATEGORIA -> {
                exigir(acao.id() != null, "Qual categoria você quer renomear?");
                validarCategoria(ctx, acao.id());
                exigir(acao.nome() != null, "Qual é o novo nome da categoria?");
                exigir(
                        !ctx.categoria(acao.id()).equalsIgnoreCase("Outros"),
                        "A categoria Outros é usada como padrão e não pode ser renomeada por"
                                + " aqui.");
                exigir(
                        ctx.categorias().stream()
                                .noneMatch(k ->
                                        k.id() != acao.id()
                                                && k.nome().equalsIgnoreCase(acao.nome())),
                        "Já existe uma categoria com esse nome.");
                alterar(c, "UPDATE categorias SET nome=? WHERE id=?", acao.nome(), acao.id());
                yield "✅ Categoria renomeada para "
                        + acao.nome()
                        + ". Os gastos continuam associados a ela.";
            }
            case NOVO_MES -> novoMes(c, ctx, acao.valor());
            case CONFIRMAR, CANCELAR ->
                    throw new IllegalArgumentException(
                            "Não há uma operação pendente para confirmar.");
        };
    }

    public static void exigir(boolean condicao, String mensagem) {
        if (!condicao) throw new IllegalArgumentException(mensagem);
    }

    private static void validarCategoria(ContextoFinanceiro ctx, int id) {
        exigir(
                ctx.categorias().stream().anyMatch(k -> k.id() == id),
                "Não encontrei essa categoria. Qual categoria você quer usar?");
    }

    private static ContextoFinanceiro.Gasto gasto(ContextoFinanceiro ctx, Integer id) {
        exigir(
                id != null,
                "Qual gasto você quer alterar? Informe o ID ou uma descrição que identifique um"
                        + " único gasto.");
        return ctx.gastos().stream()
                .filter(g -> g.id() == id)
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Não encontrei esse gasto. Consulte gastos para conferir o ID."));
    }

    private static ContextoFinanceiro.Planejamento planejamento(
            ContextoFinanceiro ctx, Integer id) {
        exigir(id != null, "Qual planejamento você quer alterar ou finalizar?");
        return ctx.planejamentos().stream()
                .filter(p -> p.id() == id)
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException("Não encontrei esse planejamento ativo."));
    }

    public String descreverConfirmacao(ContextoFinanceiro ctx, List<Acao> acoes) {
        StringBuilder b = new StringBuilder("Confirma estas operações?\n");
        for (Acao a : acoes) {
            if (a.tipo() == Acao.Tipo.EXCLUIR_GASTO) {
                var g = gasto(ctx, a.id());
                b.append("\nExcluir gasto ID ")
                        .append(g.id())
                        .append(": ")
                        .append(g.descricao())
                        .append(" — R$ ")
                        .append(dinheiro(g.valor()));
            } else if (a.tipo() == Acao.Tipo.NOVO_MES) {
                exigir(a.valor() != null, "Qual será o orçamento do novo mês?");
                exigir(ctx.mes() != null, "O mês atual não está configurado.");
                b.append("\nArquivar ")
                        .append(ctx.gastos().size())
                        .append(" gastos de ")
                        .append(ctx.mes())
                        .append(" e iniciar ")
                        .append(YearMonth.parse(ctx.mes()).plusMonths(1))
                        .append(" com R$ ")
                        .append(dinheiro(a.valor()));
            } else
                b.append("\n")
                        .append(a.tipo())
                        .append(" — ")
                        .append(a.descricao() == null ? "" : a.descricao());
        }
        return b + "\n\nResponda confirmar ou cancelar. Nada foi alterado ainda.";
    }

    private String novoMes(Connection c, ContextoFinanceiro ctx, BigDecimal valor)
            throws SQLException {
        exigir(valor != null, "Qual é o orçamento do novo mês?");
        exigir(ctx.mes() != null, "O mês atual não está configurado.");
        String proximo = YearMonth.parse(ctx.mes()).plusMonths(1).toString();
        try (PreparedStatement s =
                c.prepareStatement("SELECT 1 FROM historico_orcamentos WHERE mes_ano=?")) {
            s.setString(1, ctx.mes());
            try (ResultSet r = s.executeQuery()) {
                exigir(
                        !r.next(),
                        "Esse mês já está arquivado. Confira o histórico antes de continuar.");
            }
        }
        alterar(
                c,
                "INSERT INTO historico_orcamentos(mes_ano,valor) VALUES(?,?)",
                ctx.mes(),
                ctx.orcamento());
        alterar(
                c,
                "INSERT INTO historico_gastos(mes_ano,descricao,valor,categoria_id) SELECT"
                        + " ?,descricao,valor,categoria_id FROM gastos",
                ctx.mes());
        alterar(c, "DELETE FROM gastos");
        alterar(
                c,
                "INSERT INTO orcamento(id,valor) VALUES(1,?) ON CONFLICT(id) DO UPDATE SET"
                        + " valor=excluded.valor",
                valor);
        alterar(c, "UPDATE controle_mes SET mes_ano=? WHERE id=1", proximo);
        return "✅ Mês "
                + ctx.mes()
                + " arquivado e "
                + proximo
                + " iniciado com R$ "
                + dinheiro(valor)
                + ". Os planejamentos ativos foram preservados.";
    }

    private static void preencher(PreparedStatement s, Object... valores) throws SQLException {
        for (int i = 0; i < valores.length; i++) s.setObject(i + 1, valores[i]);
    }

    private static void alterar(Connection c, String sql, Object... valores) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            preencher(s, valores);
            s.executeUpdate();
        }
    }

    private static int inserir(Connection c, String sql, Object... valores) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            preencher(s, valores);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new SQLException("Gravação sem identificação.");
                return r.getInt(1);
            }
        }
    }
}
