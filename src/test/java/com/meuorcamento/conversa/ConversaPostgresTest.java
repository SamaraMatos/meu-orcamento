package com.meuorcamento.conversa;

import static org.junit.jupiter.api.Assertions.*;

import com.meuorcamento.infraestrutura.BancoDeDados;
import com.meuorcamento.integracao.ClienteGemini;
import com.meuorcamento.webhook.EventoWhatsApp;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.*;

/** Só executa no PostgreSQL temporário documentado, nunca no Neon. */
@EnabledIfSystemProperty(named = "conversa.postgres.test", matches = "true")
class ConversaPostgresTest {
    private final FilaConversa fila = new FilaConversa();

    @BeforeAll
    static void verificarDestino() throws Exception {
        assertEquals(
                "postgresql://teste:teste@127.0.0.1:55439/meuorcamento_test",
                System.getenv("DATABASE_URL"),
                "Teste só pode usar o banco temporário local com URL exata.");
        BancoDeDados.criarTabelaEstrita();
        new FilaConversa().preparar();
    }

    @BeforeEach
    void limparSomenteBancoTemporario() throws Exception {
        try (Connection c = FilaConversa.conectar();
                Statement s = c.createStatement()) {
            s.execute(
                    "TRUNCATE"
                        + " conversa_fila,conversa_estado,mensagens_processadas,gastos,planejamentos,historico_gastos,historico_orcamentos"
                        + " RESTART IDENTITY");
            s.execute(
                    "INSERT INTO orcamento(id,valor) VALUES(1,500) ON CONFLICT(id) DO UPDATE SET"
                            + " valor=500");
            s.execute(
                    "INSERT INTO controle_mes(id,mes_ano) VALUES(1,'2026-12') ON CONFLICT(id) DO"
                            + " UPDATE SET mes_ano='2026-12'");
        }
    }

    private ServicoConversa servico(String resposta) {
        return new ServicoConversa(
                new InterpretadorConversa(
                        new ClienteGemini() {
                            @Override
                            public String gerarJson(String a, String b, byte[] c, String d) {
                                return resposta;
                            }
                        }));
    }

    private String gasto() {
        return "{\"precisaEsclarecer\":false,\"acoes\":[{\"tipo\":\"GASTO\",\"descricao\":\"Padaria\",\"valor\":35,\"categoriaId\":1}]}";
    }

    private void receber(String id, String remetente, String texto) throws Exception {
        fila.receber(new EventoWhatsApp(id, remetente, "text", texto, null));
    }

    private int quantidadeGastos() throws Exception {
        try (Connection c = FilaConversa.conectar();
                Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT count(*) FROM gastos")) {
            r.next();
            return r.getInt(1);
        }
    }

    @Test
    void duplicataEReinicioNaoRepetemGravacao() throws Exception {
        receber("m1", "5511", "gastei 35 na padaria");
        receber("m1", "5511", "gastei 35 na padaria");
        var t = fila.proximo();
        assertNotNull(t);
        String recibo = servico(gasto()).processar(t, "");
        assertEquals(1, quantidadeGastos());
        fila.repetir(t.id());
        try (Connection c = FilaConversa.conectar();
                Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE conversa_fila SET disponivel_em=now() WHERE message_id='m1'");
        }
        var retomada = fila.proximo();
        assertEquals(recibo, retomada.resposta());
        assertEquals(recibo, servico("JSON INVÁLIDO").processar(retomada, ""));
        assertEquals(1, quantidadeGastos());
        fila.enviado(t.id());
        assertNull(fila.proximo());
    }

    @Test
    void falhaNoLoteNaoGravaParteDoPedido() throws Exception {
        receber("m1", "5511", "padaria e gasolina");
        String json =
                "{\"precisaEsclarecer\":false,\"acoes\":[{\"tipo\":\"GASTO\",\"descricao\":\"Padaria\",\"valor\":35,\"categoriaId\":1},"
                    + "{\"tipo\":\"GASTO\",\"descricao\":\"Gasolina\",\"valor\":40,\"categoriaId\":999}]}";
        String resposta = servico(json).processar(fila.proximo(), "");
        assertTrue(resposta.contains("categoria"));
        assertEquals(0, quantidadeGastos());
    }

    @Test
    void perguntaMantemContextoSoDoRemetente() throws Exception {
        receber("m1", "5511", "gastei na padaria");
        var t = fila.proximo();
        servico("{\"precisaEsclarecer\":true,\"pergunta\":\"Quanto você gastou?\",\"acoes\":[]}")
                .processar(t, "");
        fila.enviado(t.id());
        receber("m2", "5511", "35 reais");
        receber("m3", "5522", "saldo");
        assertEquals("5511", fila.proximo().remetente());
        try (Connection c = FilaConversa.conectar();
                Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT remetente,historico FROM conversa_estado")) {
            assertTrue(r.next());
            assertEquals("5511", r.getString(1));
            assertTrue(r.getString(2).contains("Quanto"));
            assertFalse(r.next());
        }
    }

    @Test
    void exclusaoSoAconteceDepoisDaConfirmacao() throws Exception {
        receber("m1", "5511", "padaria 35");
        var t = fila.proximo();
        servico(gasto()).processar(t, "");
        fila.enviado(t.id());
        receber("m2", "5511", "exclua o gasto 1");
        t = fila.proximo();
        String pergunta =
                servico(
                                "{\"precisaEsclarecer\":false,\"acoes\":[{\"tipo\":\"EXCLUIR_GASTO\",\"id\":1}]}")
                        .processar(t, "");
        assertTrue(pergunta.contains("Confirma"));
        assertEquals(1, quantidadeGastos());
        fila.enviado(t.id());
        receber("m3", "5511", "confirmar");
        String recibo = servico("").processar(fila.proximo(), "");
        assertTrue(recibo.contains("excluído"));
        assertEquals(0, quantidadeGastos());
    }

    @Test
    void outroRemetenteNaoConfirmaPedidoDoPrimeiro() throws Exception {
        receber("m1", "5511", "padaria 35");
        var t = fila.proximo();
        servico(gasto()).processar(t, "");
        fila.enviado(t.id());
        receber("m2", "5511", "excluir 1");
        t = fila.proximo();
        servico("{\"precisaEsclarecer\":false,\"acoes\":[{\"tipo\":\"EXCLUIR_GASTO\",\"id\":1}]}")
                .processar(t, "");
        fila.enviado(t.id());
        receber("m3", "5522", "confirmar");
        assertTrue(servico("").processar(fila.proximo(), "").contains("Não há"));
        assertEquals(1, quantidadeGastos());
    }

    @Test
    void falhaNaConexaoDepoisDoCommitNaoSubstituiRecibo() throws Exception {
        receber("m1", "5511", "padaria 35");
        var t = fila.proximo();
        var conversa = servico(gasto());
        String recibo = conversa.processar(t, "");
        conversa.registrarFalha(t);
        try (Connection c = FilaConversa.conectar();
                Statement s = c.createStatement();
                ResultSet r =
                        s.executeQuery(
                                "SELECT resposta FROM conversa_fila WHERE message_id='m1'")) {
            assertTrue(r.next());
            assertEquals(recibo, r.getString(1));
        }
        assertEquals(1, quantidadeGastos());
    }

    @Test
    void confirmarDepoisDeMudancaNosDadosNaoExcluiRegistro() throws Exception {
        receber("m1", "5511", "padaria 35");
        var t = fila.proximo();
        servico(gasto()).processar(t, "");
        fila.enviado(t.id());
        receber("m2", "5511", "excluir 1");
        t = fila.proximo();
        servico("{\"precisaEsclarecer\":false,\"acoes\":[{\"tipo\":\"EXCLUIR_GASTO\",\"id\":1}]}")
                .processar(t, "");
        fila.enviado(t.id());
        try (Connection c = FilaConversa.conectar();
                Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE gastos SET valor=40 WHERE id=1");
        }
        receber("m3", "5511", "confirmar");
        String resposta = servico("").processar(fila.proximo(), "");
        assertTrue(resposta.contains("dados mudaram"));
        assertEquals(1, quantidadeGastos());
    }
}
