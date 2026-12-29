package com.meuorcamento.integracao;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

class ClienteGeminiTest {
    @Test
    void enviaAudioInlineESchemaEInterpretaRespostaSemApiReal() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<JsonObject> recebido = new AtomicReference<>();
        AtomicReference<String> caminho = new AtomicReference<>();
        server.createContext(
                "/",
                e -> {
                    recebido.set(
                            JsonParser.parseString(
                                            new String(
                                                    e.getRequestBody().readAllBytes(),
                                                    StandardCharsets.UTF_8))
                                    .getAsJsonObject());
                    caminho.set(e.getRequestURI().getPath());
                    String resultado =
                            "{\"precisaEsclarecer\":true,\"pergunta\":\"Quanto?\",\"acoes\":[]}";
                    JsonObject parte = new JsonObject();
                    parte.addProperty("text", resultado);
                    JsonArray partes = new JsonArray();
                    partes.add(parte);
                    JsonObject content = new JsonObject();
                    content.add("parts", partes);
                    JsonObject candidato = new JsonObject();
                    candidato.addProperty("finishReason", "STOP");
                    candidato.add("content", content);
                    JsonArray candidatos = new JsonArray();
                    candidatos.add(candidato);
                    JsonObject corpo = new JsonObject();
                    corpo.add("candidates", candidatos);
                    byte[] bytes = corpo.toString().getBytes(StandardCharsets.UTF_8);
                    e.sendResponseHeaders(200, bytes.length);
                    e.getResponseBody().write(bytes);
                    e.close();
                });
        server.start();
        try {
            ClienteGemini cliente =
                    new ClienteGemini(
                            HttpClient.newHttpClient(),
                            "chave-ficticia",
                            "modelo-teste",
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"));
            String json =
                    cliente.gerarJson(
                            "Instrução de teste", "Mensagem", new byte[] {1, 2, 3}, "audio/ogg");
            assertTrue(json.contains("Quanto"));
            assertEquals("/modelo-teste:generateContent", caminho.get());
            assertEquals(
                    "application/json",
                    recebido.get()
                            .getAsJsonObject("generationConfig")
                            .get("responseMimeType")
                            .getAsString());
            assertTrue(recebido.get().getAsJsonObject("generationConfig").has("responseSchema"));
            var dados =
                    recebido.get()
                            .getAsJsonArray("contents")
                            .get(0)
                            .getAsJsonObject()
                            .getAsJsonArray("parts")
                            .get(1)
                            .getAsJsonObject()
                            .getAsJsonObject("inlineData");
            assertEquals("AQID", dados.get("data").getAsString());
            assertEquals("audio/ogg", dados.get("mimeType").getAsString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void falhaHttpNaoExpoeCorpoDaApi() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                e -> {
                    e.sendResponseHeaders(429, -1);
                    e.close();
                });
        server.start();
        try {
            var cliente =
                    new ClienteGemini(
                            HttpClient.newHttpClient(),
                            "chave-ficticia",
                            "modelo-teste",
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"));
            var erro =
                    assertThrows(
                            java.io.IOException.class,
                            () -> cliente.gerarJson("sistema", "teste", null, null));
            assertTrue(erro.getMessage().contains("429"));
            assertFalse(erro.getMessage().contains("chave-ficticia"));
        } finally {
            server.stop(0);
        }
    }
}
