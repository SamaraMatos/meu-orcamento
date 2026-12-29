package com.meuorcamento.integracao;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Set;

public class WhatsAppMidia {
    public static class AudioInvalidoException extends IOException {
        public AudioInvalidoException(String mensagem) {
            super(mensagem);
        }
    }

    public static final int LIMITE_BYTES = 12 * 1024 * 1024;

    public record Audio(byte[] bytes, String mime) {}

    private final HttpClient http =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    public Audio baixarAudio(String id, String token) throws Exception {
        if (id == null || !id.matches("[0-9]+") || token == null || token.isBlank())
            throw new IOException("Não foi possível identificar o áudio.");
        HttpRequest info =
                HttpRequest.newBuilder(URI.create("https://graph.facebook.com/v26.0/" + id))
                        .timeout(Duration.ofSeconds(25))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build();
        HttpResponse<String> resposta = http.send(info, HttpResponse.BodyHandlers.ofString());
        if (resposta.statusCode() != 200)
            throw new FalhaIntegracao("Meta metadados do audio", resposta.statusCode());
        var dados = JsonParser.parseString(resposta.body()).getAsJsonObject();
        String mime = normalizarMime(dados.get("mime_type").getAsString());
        if (dados.has("file_size") && dados.get("file_size").getAsLong() > LIMITE_BYTES)
            throw new IOException("O áudio excede 12 MB. Envie um áudio mais curto.");
        URI uri = URI.create(dados.get("url").getAsString());
        if (!urlPermitida(uri)) throw new IOException("Origem do áudio inválida.");
        HttpRequest download =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(40))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build();
        HttpResponse<InputStream> arquivo =
                http.send(download, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream entrada = arquivo.body()) {
            if (arquivo.statusCode() != 200) throw new FalhaIntegracao("Meta download do audio", arquivo.statusCode());
            var leitura =
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                        try {
                            return entrada.readNBytes(LIMITE_BYTES + 1);
                        } catch (IOException e) {
                            throw new java.util.concurrent.CompletionException(e);
                        }
                    });
            byte[] bytes = leitura.get(40, java.util.concurrent.TimeUnit.SECONDS);
            if (bytes.length == 0 || bytes.length > LIMITE_BYTES)
                throw new IOException("Envie um áudio não vazio de até 12 MB.");
            return new Audio(bytes, mime);
        }
    }

    static boolean urlPermitida(URI uri) {
        String host = uri.getHost();
        return "https".equals(uri.getScheme())
                && uri.getUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && host != null
                && (host.equals("fbsbx.com")
                        || host.endsWith(".fbsbx.com")
                        || host.endsWith(".facebook.com")
                        || host.endsWith(".fbcdn.net"));
    }

    static String normalizarMime(String mime) throws IOException {
        String base = mime.split(";", 2)[0].trim().toLowerCase(java.util.Locale.ROOT);
        if (base.equals("audio/opus")) base = "audio/ogg";
        if (base.equals("audio/mp3")) base = "audio/mpeg";
        if (!Set.of(
                        "audio/ogg",
                        "audio/mpeg",
                        "audio/mp4",
                        "audio/wav",
                        "audio/flac",
                        "audio/aac",
                        "audio/amr")
                .contains(base)) throw new IOException("Formato de áudio não suportado.");
        return base;
    }
}
