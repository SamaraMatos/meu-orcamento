package com.meuorcamento.infraestrutura;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Configuração JDBC compatível com conexões diretas e pooled do Neon. */
final class ConfiguracaoPostgres {
    private final String jdbcUrl;
    private final Properties propriedades;

    private ConfiguracaoPostgres(String jdbcUrl, Properties propriedades) {
        this.jdbcUrl = jdbcUrl;
        this.propriedades = propriedades;
    }

    static ConfiguracaoPostgres ler(String endereco) {
        if (endereco == null || endereco.isBlank())
            throw new IllegalArgumentException("DATABASE_URL ausente.");
        URI uri;
        try {
            uri = URI.create(endereco.trim());
        } catch (IllegalArgumentException e) {
            // Não propagar a URI original na mensagem da exceção.
            throw new IllegalArgumentException("DATABASE_URL inválida.");
        }
        if (!("postgresql".equals(uri.getScheme()) || "postgres".equals(uri.getScheme()))
                || uri.getHost() == null || uri.getRawUserInfo() == null
                || uri.getPath() == null || uri.getPath().length() < 2)
            throw new IllegalArgumentException("Formato da DATABASE_URL inválido.");

        String[] credenciais = uri.getRawUserInfo().split(":", 2);
        if (credenciais.length != 2 || credenciais[0].isBlank())
            throw new IllegalArgumentException("Credenciais ausentes na DATABASE_URL.");

        Properties propriedades = new Properties();
        propriedades.setProperty("user", decodificar(credenciais[0]));
        propriedades.setProperty("password", decodificar(credenciais[1]));
        propriedades.setProperty("connectTimeout", "10");
        propriedades.setProperty("socketTimeout", "45");
        // PgBouncer pode rejeitar opções de sessão enviadas no pacote de inicialização.
        // Limites de SQL são aplicados pelos Statements, não por startup options.
        int porta = uri.getPort() == -1 ? 5432 : uri.getPort();
        String jdbcUrl = "jdbc:postgresql://" + uri.getHost() + ":" + porta
                + uri.getRawPath() + "?sslmode=require";
        return new ConfiguracaoPostgres(jdbcUrl, propriedades);
    }

    private static String decodificar(String valor) {
        // Em user-info de uma URI, '+' é um caractere literal, não um espaço de formulário.
        return URLDecoder.decode(valor.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    String jdbcUrl() { return jdbcUrl; }
    Properties propriedades() { return propriedades; }

    @Override public String toString() { return "ConfiguracaoPostgres[credenciais protegidas]"; }
}
