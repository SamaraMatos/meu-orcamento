package com.meuorcamento.infraestrutura;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConfiguracaoPostgresTest {
    @Test void naoEnviaStartupOptionsParaNeonPooled() {
        var c = ConfiguracaoPostgres.ler("postgresql://teste:senha-ficticia@exemplo-pooler.neon.tech/neondb");
        assertFalse(c.propriedades().containsKey("options"));
        assertTrue(c.jdbcUrl().endsWith("/neondb?sslmode=require"));
        assertEquals("10", c.propriedades().getProperty("connectTimeout"));
        assertEquals("45", c.propriedades().getProperty("socketTimeout"));
    }

    @Test void preservaMaisLiteralNaSenha() {
        var c = ConfiguracaoPostgres.ler("postgresql://teste:abc+def@localhost/neondb");
        assertEquals("abc+def", c.propriedades().getProperty("password"));
    }

    @Test void decodificaCredenciaisUmaUnicaVez() {
        var c = ConfiguracaoPostgres.ler("postgresql://nome%3Aparte:abc%252F%2B%3Adef@localhost/neondb");
        assertEquals("nome:parte", c.propriedades().getProperty("user"));
        assertEquals("abc%2F+:def", c.propriedades().getProperty("password"));
    }

    @Test void mantemConexaoDiretaEPortaExplicita() {
        var c = ConfiguracaoPostgres.ler("postgres://teste:teste@127.0.0.1:55439/meuorcamento_test");
        assertEquals("jdbc:postgresql://127.0.0.1:55439/meuorcamento_test?sslmode=require", c.jdbcUrl());
    }

    @Test void erroDeFormatoNaoExpoeSegredo() {
        String segredo = "senha-ficticia-privada";
        var e = assertThrows(IllegalArgumentException.class, () ->
                ConfiguracaoPostgres.ler("postgresql://teste:" + segredo + " @localhost/neondb"));
        assertFalse(e.getMessage().contains(segredo));
        assertNull(e.getCause());
    }

    @Test void diagnosticoExibeSqlStateSemMensagemComCredenciais() {
        var erro = new SQLException("password authentication failed: senha-ficticia-privada", "28P01");
        String d = BancoDeDados.diagnosticoSeguro(erro);
        assertTrue(d.contains("28P01"));
        assertFalse(d.contains("senha-ficticia-privada"));
    }
}
