package com.meuorcamento.integracao;

import com.google.gson.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Base64;

/** Uma chamada multimodal: o áudio é interpretado pelo mesmo modelo que recebe texto. */
public class ClienteGemini {
    private final HttpClient http;
    private final String chave;
    private final String modelo;
    private final URI endpoint;

    public ClienteGemini() {
        this(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build(),
                System.getenv("GEMINI_API_KEY"),
                System.getenv().getOrDefault("GEMINI_MODEL", "gemini-3.5-flash-lite"),
                URI.create("https://generativelanguage.googleapis.com/v1beta/models/"));
    }

    ClienteGemini(HttpClient http, String chave, String modelo, URI endpoint) {
        this.http = http;
        this.chave = chave;
        this.modelo = modelo;
        this.endpoint = endpoint;
    }

    public String gerarJson(String instrucao, String mensagem, byte[] audio, String mime)
            throws Exception {
        if (chave == null || chave.isBlank()) throw new IOException("Gemini não configurado.");
        if (!modelo.matches("[a-zA-Z0-9._-]+")) throw new IOException("Modelo Gemini inválido.");
        JsonArray partes = new JsonArray();
        JsonObject texto = new JsonObject();
        texto.addProperty("text", mensagem);
        partes.add(texto);
        if (audio != null) {
            JsonObject dados = new JsonObject();
            dados.addProperty("mimeType", mime);
            dados.addProperty("data", Base64.getEncoder().encodeToString(audio));
            JsonObject parte = new JsonObject();
            parte.add("inlineData", dados);
            partes.add(parte);
        }
        JsonObject conteudo = new JsonObject();
        conteudo.addProperty("role", "user");
        conteudo.add("parts", partes);
        JsonArray conteudos = new JsonArray();
        conteudos.add(conteudo);
        JsonObject sistemaParte = new JsonObject();
        sistemaParte.addProperty("text", instrucao);
        JsonArray sistemaPartes = new JsonArray();
        sistemaPartes.add(sistemaParte);
        JsonObject sistema = new JsonObject();
        sistema.add("parts", sistemaPartes);
        JsonObject config = new JsonObject();
        config.addProperty("temperature", 0);
        config.addProperty("responseMimeType", "application/json");
        config.addProperty("maxOutputTokens", 8192);
        config.add("responseSchema", esquema());
        JsonObject corpo = new JsonObject();
        corpo.add("systemInstruction", sistema);
        corpo.add("contents", conteudos);
        corpo.add("generationConfig", config);
        HttpRequest request =
                HttpRequest.newBuilder(endpoint.resolve("./" + modelo + ":generateContent"))
                        .timeout(Duration.ofSeconds(90))
                        .header("Content-Type", "application/json")
                        .header("x-goog-api-key", chave)
                        .POST(HttpRequest.BodyPublishers.ofString(corpo.toString()))
                        .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            // Não registrar corpo, transcrição, credenciais ou dados financeiros.
            throw new IOException("Gemini indisponível (HTTP " + response.statusCode() + ").");
        }
        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        JsonObject candidato = json.getAsJsonArray("candidates").get(0).getAsJsonObject();
        if (!"STOP".equals(candidato.get("finishReason").getAsString()))
            throw new IOException("Gemini não concluiu a interpretação.");
        StringBuilder resultado = new StringBuilder();
        for (JsonElement parte : candidato.getAsJsonObject("content").getAsJsonArray("parts")) {
            JsonObject p = parte.getAsJsonObject();
            if (p.has("text") && (!p.has("thought") || !p.get("thought").getAsBoolean()))
                resultado.append(p.get("text").getAsString());
        }
        return resultado.toString();
    }

    private static JsonObject esquema() {
        JsonObject raiz =
                JsonParser.parseString(
                                """
                                {"type":"OBJECT","properties":{
                                  "precisaEsclarecer":{"type":"BOOLEAN"},
                                  "pergunta":{"type":"STRING","nullable":true},
                                  "transcricao":{"type":"STRING","nullable":true},
                                  "resposta":{"type":"STRING","nullable":true},
                                  "acoes":{"type":"ARRAY","maxItems":10,"items":{"type":"OBJECT","properties":{
                                    "tipo":{"type":"STRING"},"id":{"type":"INTEGER","nullable":true},
                                    "descricao":{"type":"STRING","nullable":true},"valor":{"type":"NUMBER","nullable":true},
                                    "categoriaId":{"type":"INTEGER","nullable":true},"nome":{"type":"STRING","nullable":true}
                                  },"required":["tipo"]}}
                                },"required":["precisaEsclarecer","acoes"]}
                                """)
                        .getAsJsonObject();
        JsonArray tipos = new JsonArray();
        for (var tipo : com.meuorcamento.conversa.Acao.Tipo.values()) tipos.add(tipo.name());
        raiz.getAsJsonObject("properties")
                .getAsJsonObject("acoes")
                .getAsJsonObject("items")
                .getAsJsonObject("properties")
                .getAsJsonObject("tipo")
                .add("enum", tipos);
        return raiz;
    }
}
