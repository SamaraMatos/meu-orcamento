package com.meuorcamento.webhook;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercita a entrada HTTP real com áudio fictício e sem Meta, Gemini ou banco. */
class RecepcaoWebhookTest {
    private HttpServer server;
    private static final String SEGREDO = "segredo-ficticio";
    private static final String CORPO = """
        {"entry":[{"changes":[{"value":{
          "metadata":{"phone_number_id":"123"},
          "messages":[{"id":"m1","from":"5500000000001","type":"audio","audio":{"id":"456"}}]
        }}]}]}
        """;

    private void iniciar(boolean pronto, Predicate<String> autorizado, RecepcaoWebhook.Recebedor fila) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/webhook", new RecepcaoWebhook(() -> pronto, SEGREDO, "123", autorizado, fila));
        server.start();
    }
    @AfterEach void fechar() { if(server != null) server.stop(0); }
    private String assinar(String corpo) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SEGREDO.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(corpo.getBytes(StandardCharsets.UTF_8)));
    }
    private HttpResponse<String> enviar(String corpo, String assinatura) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/webhook"))
                .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
        if(assinatura != null) req.header("X-Hub-Signature-256", assinatura);
        return HttpClient.newHttpClient().send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void audioAssinadoEAutorizadoChegaNaFila() throws Exception {
        AtomicReference<EventoWhatsApp> recebido = new AtomicReference<>();
        iniciar(true, n -> n.equals("5500000000001"), e -> { recebido.set(e); return true; });
        assertEquals(200, enviar(CORPO, assinar(CORPO)).statusCode());
        assertEquals("audio", recebido.get().tipo());
        assertEquals("456", recebido.get().midiaId());
    }
    @Test void assinaturaIncorretaNaoChegaNaFila() throws Exception {
        iniciar(true, n -> true, e -> { fail("Assinatura inválida não pode gravar"); return true; });
        assertEquals(401, enviar(CORPO, "sha256=" + "0".repeat(64)).statusCode());
    }
    @Test void assinaturaAusenteNaoChegaNaFila() throws Exception {
        iniciar(true, n -> true, e -> { fail("Sem assinatura não pode gravar"); return true; });
        assertEquals(401, enviar(CORPO, null).statusCode());
    }
    @Test void remetenteNaoAutorizadoEhIgnorado() throws Exception {
        iniciar(true, n -> false, e -> { fail("Não autorizado não pode gravar"); return true; });
        assertEquals(200, enviar(CORPO, assinar(CORPO)).statusCode());
    }
    @Test void numeroComercialDiferenteEhIgnorado() throws Exception {
        iniciar(true, n -> true, e -> { fail("Outro número comercial não pode gravar"); return true; });
        String outro = CORPO.replace("\"123\"", "\"999\"");
        assertEquals(200, enviar(outro, assinar(outro)).statusCode());
    }
    @Test void bancoIndisponivelNaoConfirmaRecebimento() throws Exception {
        iniciar(true, n -> true, e -> { throw new SQLException("Falha fictícia", "08006"); });
        assertEquals(503, enviar(CORPO, assinar(CORPO)).statusCode());
    }
    @Test void inicializacaoPendenteNaoConfirmaRecebimento() throws Exception {
        iniciar(false, n -> true, e -> { fail("Ainda não está pronto"); return true; });
        assertEquals(503, enviar(CORPO, assinar(CORPO)).statusCode());
    }
    @Test void eventoDuplicadoEhConfirmadoSemReexecucao() throws Exception {
        AtomicInteger chamadas = new AtomicInteger();
        iniciar(true, n -> true, e -> { chamadas.incrementAndGet(); return false; });
        assertEquals(200, enviar(CORPO, assinar(CORPO)).statusCode());
        assertEquals(1, chamadas.get());
    }

    @Test void statusDeFalhaDeEntregaNaoEntraNaFilaComoNovoPedido() throws Exception {
        iniciar(true, n -> true, e -> { fail("Status não é pedido financeiro"); return true; });
        String corpo = "{\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"123\"},"
                + "\"statuses\":[{\"id\":\"wamid.ficticio\",\"status\":\"failed\",\"errors\":[{\"code\":131026}]}]}}]}]}";
        assertEquals(200, enviar(corpo, assinar(corpo)).statusCode());
    }
}
