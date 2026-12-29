package com.meuorcamento.integracao;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class EnvioWhatsAppTest {
    private HttpServer server;
    private EnvioWhatsApp servidor(int status, String resposta) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", e -> {
            e.getRequestBody().readAllBytes();
            byte[] b = resposta.getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(status, b.length); e.getResponseBody().write(b); e.close();
        }); server.start();
        return new EnvioWhatsApp("token-ficticio", "123", HttpClient.newHttpClient(),
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"));
    }
    @AfterEach void fechar() { if (server != null) server.stop(0); }
    @Test void aceiteComIdNaoEhConfundidoComErroDeApi() throws Exception {
        var envio = servidor(200, "{\"messages\":[{\"id\":\"wamid.ficticio\"}]}");
        assertDoesNotThrow(() -> envio.enviar("5500000000001", "Saldo de teste: R$ 10,00"));
    }
    @Test void resposta200SemMensagemNaoEhMarcadaComoSucesso() throws Exception {
        var envio = servidor(200, "{\"error\":{\"message\":\"conteudo-privado\"}}");
        var erro = assertThrows(java.io.IOException.class, () -> envio.enviar("5500000000001", "Teste"));
        assertFalse(erro.getMessage().contains("conteudo-privado"));
    }
    @Test void rejeicaoHttpEhSinalizadaSemExporCorpo() throws Exception {
        var envio = servidor(400, "{\"error\":{\"message\":\"conteudo-privado\"}}");
        var erro = assertThrows(FalhaIntegracao.class, () -> envio.enviar("5500000000001", "Teste"));
        assertEquals(400, erro.status()); assertFalse(erro.getMessage().contains("conteudo-privado"));
    }
}
