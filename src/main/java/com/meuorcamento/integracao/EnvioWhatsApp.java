package com.meuorcamento.integracao;

import com.google.gson.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

public class EnvioWhatsApp {
    private final String token, telefone;
    private final HttpClient cliente =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public EnvioWhatsApp(String token, String telefone) {
        this.token = token;
        this.telefone = telefone;
    }

    public void enviar(String numero, String texto) throws Exception {
        for (String parte : dividir(texto)) {
            String corpo =
                    new Gson()
                            .toJson(
                                    Map.of(
                                            "messaging_product",
                                            "whatsapp",
                                            "to",
                                            numero,
                                            "type",
                                            "text",
                                            "text",
                                            Map.of("body", parte)));
            var request =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "https://graph.facebook.com/v26.0/"
                                                    + telefone
                                                    + "/messages"))
                            .timeout(Duration.ofSeconds(30))
                            .header("Authorization", "Bearer " + token)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(corpo))
                            .build();
            var resposta = cliente.send(request, HttpResponse.BodyHandlers.ofString());
            if (resposta.statusCode() < 200 || resposta.statusCode() >= 300)
                throw new IOException(
                        "Falha ao enviar resposta (HTTP " + resposta.statusCode() + ").");
        }
    }

    public static List<String> dividir(String texto) {
        if (texto == null || texto.isBlank()) throw new IllegalArgumentException("Resposta vazia.");
        List<String> partes = new ArrayList<>();
        String restante = texto;
        while (restante.length() > 3500) {
            int corte = restante.lastIndexOf('\n', 3500);
            if (corte < 1000) corte = 3500;
            if (Character.isHighSurrogate(restante.charAt(corte - 1))) corte--;
            partes.add(restante.substring(0, corte));
            restante = restante.substring(corte).stripLeading();
        }
        if (!restante.isEmpty()) partes.add(restante);
        return partes;
    }
}
