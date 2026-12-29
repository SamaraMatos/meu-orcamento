package com.meuorcamento.conversa;

import static org.junit.jupiter.api.Assertions.*;

import com.meuorcamento.integracao.ClienteGemini;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

class InterpretadorConversaTest {
    private String decisao(String acao) {
        return "{\"precisaEsclarecer\":false,\"acoes\":[" + acao + "]}";
    }

    @Test
    void gastoEstruturadoPreservaCentavos() {
        var d =
                InterpretadorConversa.decodificar(
                        decisao(
                                "{\"tipo\":\"GASTO\",\"descricao\":\"Padaria\",\"valor\":35.50,\"categoriaId\":2}"));
        assertEquals(new BigDecimal("35.50"), d.acoes().getFirst().valor());
    }

    @Test
    void perguntaNaoAutorizaAcoes() {
        var d =
                InterpretadorConversa.decodificar(
                        "{\"precisaEsclarecer\":true,\"pergunta\":\"Quanto você"
                                + " gastou?\",\"acoes\":[]}");
        assertTrue(d.precisaEsclarecer());
    }

    @Test
    void tipoDesconhecidoNaoExecuta() {
        assertThrows(
                IllegalArgumentException.class,
                () -> InterpretadorConversa.decodificar(decisao("{\"tipo\":\"EXECUTAR_SQL\"}")));
    }

    @Test
    void sqlNaRespostaNaoViraComando() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        InterpretadorConversa.decodificar(
                                decisao("{\"tipo\":\"GASTO\",\"sql\":\"DELETE FROM gastos\"}")));
    }

    @Test
    void idFracionarioNaoEhTruncado() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        InterpretadorConversa.decodificar(
                                decisao("{\"tipo\":\"EXCLUIR_GASTO\",\"id\":1.5}")));
    }

    @Test
    void zeroNegativoEExcessoDeCentavosSaoRecusados() {
        for (String valor : List.of("0", "-10", "1.234", "1e309")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            InterpretadorConversa.decodificar(
                                    decisao("{\"tipo\":\"GASTO\",\"valor\":" + valor + "}")));
        }
    }

    @Test
    void confirmacaoNaoPodeVirMisturadaComNovoGasto() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        InterpretadorConversa.decodificar(
                                "{\"precisaEsclarecer\":false,\"acoes\":[{\"tipo\":\"CONFIRMAR\"},{\"tipo\":\"GASTO\",\"valor\":10}]}"));
    }

    @Test
    void exclusaoENovoMesPedemConfirmacao() {
        assertTrue(new Acao(Acao.Tipo.EXCLUIR_GASTO, 1, null, null, null, null).exigeConfirmacao());
        assertTrue(
                new Acao(Acao.Tipo.NOVO_MES, null, null, new BigDecimal("2000"), null, null)
                        .exigeConfirmacao());
        assertFalse(
                new Acao(Acao.Tipo.GASTO, null, "Café", BigDecimal.TEN, 1, null)
                        .exigeConfirmacao());
    }

    @Test
    void consultarSaldoNaoChamaModelo() throws Exception {
        ClienteGemini proibido =
                new ClienteGemini() {
                    @Override
                    public String gerarJson(String a, String b, byte[] c, String d) {
                        fail("Não deveria chamar API");
                        return "";
                    }
                };
        ContextoFinanceiro ctx =
                new ContextoFinanceiro(List.of(), List.of(), List.of(), BigDecimal.ZERO, "2026-12");
        var d =
                new InterpretadorConversa(proibido)
                        .interpretar("saldo", null, null, ctx, "[]", false);
        assertEquals(Acao.Tipo.SALDO, d.acoes().getFirst().tipo());
    }

    @Test
    void audioEContextoSaoEnviadosAoMesmoInterpretador() throws Exception {
        byte[] audio = {1, 2, 3};
        ClienteGemini falso =
                new ClienteGemini() {
                    @Override
                    public String gerarJson(
                            String instrucao, String mensagem, byte[] bytes, String mime) {
                        assertArrayEquals(audio, bytes);
                        assertEquals("audio/ogg", mime);
                        assertTrue(mensagem.contains("financeiro"));
                        assertTrue(mensagem.contains("Quanto"));
                        return decisao(
                                "{\"tipo\":\"GASTO\",\"descricao\":\"Padaria\",\"valor\":35,\"categoriaId\":1}");
                    }
                };
        var ctx =
                new ContextoFinanceiro(
                        List.of(new ContextoFinanceiro.Categoria(1, "Mercado")),
                        List.of(),
                        List.of(),
                        BigDecimal.ZERO,
                        "2026-12");
        var d =
                new InterpretadorConversa(falso)
                        .interpretar(
                                "", audio, "audio/ogg", ctx, "[{\"pergunta\":\"Quanto?\"}]", false);
        assertEquals(Acao.Tipo.GASTO, d.acoes().getFirst().tipo());
    }
}
