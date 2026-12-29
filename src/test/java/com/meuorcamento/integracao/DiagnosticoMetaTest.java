package com.meuorcamento.integracao;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class DiagnosticoMetaTest {
    private HttpServer server;
    private final AtomicInteger consultas = new AtomicInteger();
    private DiagnosticoMeta iniciar(int statusApp, String corpoApp, int statusToken, String corpoToken) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", e -> {
            consultas.incrementAndGet();
            assertEquals("Bearer 123|segredo-ficticio", e.getRequestHeaders().getFirst("Authorization"));
            boolean token = e.getRequestURI().getPath().endsWith("debug_token");
            byte[] b = (token ? corpoToken : corpoApp).getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(token ? statusToken : statusApp, b.length);
            e.getResponseBody().write(b); e.close();
        });
        server.start();
        return new DiagnosticoMeta(HttpClient.newHttpClient(), URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"));
    }
    @AfterEach void fechar() { if (server != null) server.stop(0); }

    @Test void segredoAceitoETokenDoMesmoAplicativo() throws Exception {
        var d = iniciar(200, "{\"id\":\"123\"}", 200, "{\"data\":{\"is_valid\":true,\"app_id\":\"123\"}}");
        String r = String.join("\n", d.consultar("123", "segredo-ficticio", "token-ficticio"));
        assertTrue(r.contains("App Secret ACEITO")); assertTrue(r.contains("mesmoAplicativo=true"));
        assertEquals(2, consultas.get());
        assertFalse(r.contains("segredo-ficticio")); assertFalse(r.contains("token-ficticio"));
    }
    @Test void erroDoSegredoNaoExpoeMensagemDaApiNemConsultaToken() throws Exception {
        var d = iniciar(400, "{\"error\":{\"code\":190,\"message\":\"segredo-ficticio token-ficticio\"}}", 200, "{}");
        String r = String.join("\n", d.consultar("123", "segredo-ficticio", "token-ficticio"));
        assertTrue(r.contains("NAO VALIDADO")); assertTrue(r.contains("codigo=190"));
        assertEquals(1, consultas.get()); assertFalse(r.contains("segredo-ficticio")); assertFalse(r.contains("token-ficticio"));
    }
    @Test void distingueAplicativoDoTokenSemDesativarVerificacao() throws Exception {
        var d = iniciar(200, "{\"id\":\"123\"}", 200, "{\"data\":{\"is_valid\":true,\"app_id\":\"999\"}}");
        String r = String.join("\n", d.consultar("123", "segredo-ficticio", "token-ficticio"));
        assertTrue(r.contains("aplicativoDoToken=999")); assertTrue(r.contains("mesmoAplicativo=false"));
    }
    @Test void falhaDeInspecaoNaoEhRotuladaComoSegredoInvalido() throws Exception {
        var d = iniciar(200, "{\"id\":\"123\"}", 403, "{\"error\":{\"code\":100}}");
        String r = String.join("\n", d.consultar("123", "segredo-ficticio", "token-ficticio"));
        assertTrue(r.contains("App Secret ACEITO")); assertTrue(r.contains("nao foi possivel inspecionar"));
        assertFalse(r.contains("NAO VALIDADO"));
    }
}
