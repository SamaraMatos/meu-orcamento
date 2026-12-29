package com.meuorcamento.conversa;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.*;
import java.util.List;

/** Banco SQLite temporário em memória: nunca usa DATABASE_URL nem dados reais. */
class ExecutorAcoesTest {
    private Connection c;
    private final ExecutorAcoes executor = new ExecutorAcoes();

    @BeforeEach
    void abrirBancoIsolado() throws Exception {
        c = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE categorias(id INTEGER PRIMARY KEY,nome TEXT UNIQUE)");
            s.execute("INSERT INTO categorias VALUES(1,'Outros'),(2,'Mercado'),(3,'Lazer')");
            s.execute(
                    "CREATE TABLE gastos(id INTEGER PRIMARY KEY AUTOINCREMENT,descricao TEXT,valor"
                            + " NUMERIC,categoria_id INTEGER)");
            s.execute(
                    "CREATE TABLE planejamentos(id INTEGER PRIMARY KEY AUTOINCREMENT,descricao"
                            + " TEXT,valor_estimado NUMERIC,status TEXT)");
            s.execute("CREATE TABLE orcamento(id INTEGER PRIMARY KEY,valor NUMERIC)");
            s.execute("INSERT INTO orcamento VALUES(1,500)");
            s.execute("CREATE TABLE controle_mes(id INTEGER PRIMARY KEY,mes_ano TEXT)");
            s.execute("INSERT INTO controle_mes VALUES(1,'2026-12')");
            s.execute("CREATE TABLE historico_orcamentos(mes_ano TEXT PRIMARY KEY,valor NUMERIC)");
            s.execute(
                    "CREATE TABLE historico_gastos(id INTEGER PRIMARY KEY AUTOINCREMENT,mes_ano"
                            + " TEXT,descricao TEXT,valor NUMERIC,categoria_id INTEGER)");
        }
    }

    @AfterEach
    void fechar() throws Exception {
        c.close();
    }

    private Acao gasto() {
        return new Acao(Acao.Tipo.GASTO, null, "Padaria", new BigDecimal("35.50"), 2, null);
    }

    @Test
    void cadastraComCategoriaExistenteERetornaIdReal() throws Exception {
        String recibo = executor.executar(c, gasto(), null);
        var ctx = ContextoFinanceiro.carregar(c);
        assertEquals(1, ctx.gastos().size());
        assertEquals(2, ctx.gastos().getFirst().categoriaId());
        assertEquals(0, new BigDecimal("35.50").compareTo(ctx.totalGastos()));
        assertTrue(recibo.contains("Categoria: Mercado"));
        assertTrue(recibo.contains("ID: 1"));
    }

    @Test
    void omitirCategoriaNaEdicaoMantemDescricaoValorECategoria() throws Exception {
        executor.executar(c, gasto(), null);
        executor.executar(c, new Acao(Acao.Tipo.EDITAR_GASTO, 1, null, null, null, null), null);
        var g = ContextoFinanceiro.carregar(c).gastos().getFirst();
        assertEquals("Padaria", g.descricao());
        assertEquals(2, g.categoriaId());
        assertEquals(0, new BigDecimal("35.50").compareTo(g.valor()));
    }

    @Test
    void mudaSoACategoriaSemMexerNoSaldo() throws Exception {
        executor.executar(c, gasto(), null);
        executor.executar(c, new Acao(Acao.Tipo.EDITAR_GASTO, 1, null, null, 3, null), null);
        var ctx = ContextoFinanceiro.carregar(c);
        assertEquals(3, ctx.gastos().getFirst().categoriaId());
        assertEquals(0, new BigDecimal("35.50").compareTo(ctx.totalGastos()));
        assertTrue(ctx.resumo().contains("Lazer: R$ 35,50"));
    }

    @Test
    void categoriaInventadaNaoEhGravada() throws Exception {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        executor.executar(
                                c,
                                new Acao(Acao.Tipo.GASTO, null, "Café", BigDecimal.TEN, 999, null),
                                null));
        assertTrue(ContextoFinanceiro.carregar(c).gastos().isEmpty());
    }

    @Test
    void planejamentoNaoAlteraSaldoRealNemCriaGastoAoFinalizar() throws Exception {
        executor.executar(
                c,
                new Acao(Acao.Tipo.PLANEJAR, null, "Jantar", new BigDecimal("150"), null, null),
                null);
        var ctx = ContextoFinanceiro.carregar(c);
        assertTrue(ctx.gastos().isEmpty());
        assertEquals(0, new BigDecimal("150").compareTo(ctx.totalPlanejado()));
        executor.executar(c, new Acao(Acao.Tipo.FINALIZAR, 1, null, null, null, null), null);
        assertTrue(ContextoFinanceiro.carregar(c).planejamentos().isEmpty());
        assertTrue(ContextoFinanceiro.carregar(c).gastos().isEmpty());
    }

    @Test
    void descricaoComSqlEhApenasTexto() throws Exception {
        executor.executar(
                c,
                new Acao(
                        Acao.Tipo.GASTO,
                        null,
                        "Café'); DELETE FROM gastos; --",
                        BigDecimal.TEN,
                        2,
                        null),
                null);
        assertEquals(1, ContextoFinanceiro.carregar(c).gastos().size());
    }

    @Test
    void lotePodeSerDesfeitoIntegralmente() throws Exception {
        c.setAutoCommit(false);
        try {
            executor.executar(c, gasto(), null);
            executor.executar(
                    c, new Acao(Acao.Tipo.GASTO, null, "Café", BigDecimal.TEN, 999, null), null);
            fail("Categoria inexistente deveria interromper o lote");
        } catch (IllegalArgumentException e) {
            c.rollback();
        }
        assertTrue(ContextoFinanceiro.carregar(c).gastos().isEmpty());
    }

    @Test
    void exclusaoEhDescritaAntesDeExecutar() throws Exception {
        executor.executar(c, gasto(), null);
        String texto =
                executor.descreverConfirmacao(
                        ContextoFinanceiro.carregar(c),
                        List.of(new Acao(Acao.Tipo.EXCLUIR_GASTO, 1, null, null, null, null)));
        assertTrue(texto.contains("Padaria"));
        assertTrue(texto.contains("35,50"));
        assertEquals(1, ContextoFinanceiro.carregar(c).gastos().size());
    }

    @Test
    void novoMesArquivaAntesDeLimparEPreservaPlanejamentos() throws Exception {
        executor.executar(c, gasto(), null);
        executor.executar(
                c, new Acao(Acao.Tipo.PLANEJAR, null, "Jantar", BigDecimal.TEN, null, null), null);
        executor.executar(
                c,
                new Acao(Acao.Tipo.NOVO_MES, null, null, new BigDecimal("700"), null, null),
                null);
        var ctx = ContextoFinanceiro.carregar(c);
        assertEquals("2027-01", ctx.mes());
        assertTrue(ctx.gastos().isEmpty());
        assertEquals(1, ctx.planejamentos().size());
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT count(*) FROM historico_gastos")) {
            assertTrue(r.next());
            assertEquals(1, r.getInt(1));
        }
    }
}
