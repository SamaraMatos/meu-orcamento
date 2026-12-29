package com.meuorcamento.integracao;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Status assíncrono de entrega. Não guarda telefone, conteúdo ou IDs originais nos logs. */
public final class EntregaWhatsApp {
    public record Estado(String referencia, String status, List<Integer> codigos) {}
    private EntregaWhatsApp() {}

    public static String referencia(String id) {
        if (id == null || id.isBlank()) return "sem-id";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (Exception e) { throw new IllegalStateException("Não foi possível gerar referência de diagnóstico."); }
    }

    public static List<Estado> ler(String corpo, String telefoneId) {
        List<Estado> estados = new ArrayList<>();
        JsonObject raiz = JsonParser.parseString(corpo).getAsJsonObject();
        if (!raiz.has("entry")) return estados;
        for (JsonElement entry : raiz.getAsJsonArray("entry")) {
            for (JsonElement change : entry.getAsJsonObject().getAsJsonArray("changes")) {
                JsonObject valor = change.getAsJsonObject().getAsJsonObject("value");
                if (!valor.has("statuses") || !valor.has("metadata")) continue;
                if (!telefoneId.equals(valor.getAsJsonObject("metadata").get("phone_number_id").getAsString())) continue;
                for (JsonElement item : valor.getAsJsonArray("statuses")) {
                    JsonObject status = item.getAsJsonObject();
                    String nome = status.has("status") ? status.get("status").getAsString() : "desconhecido";
                    if (!Set.of("sent", "delivered", "read", "failed", "deleted", "warning").contains(nome))
                        nome = "desconhecido";
                    List<Integer> codigos = new ArrayList<>();
                    if (status.has("errors")) {
                        for (JsonElement erro : status.getAsJsonArray("errors")) {
                            JsonObject e = erro.getAsJsonObject();
                            if (e.has("code")) {
                                try { codigos.add(e.get("code").getAsBigDecimal().intValueExact()); }
                                catch (RuntimeException ignorado) { /* Não registrar detalhes livres da API. */ }
                            }
                        }
                    }
                    String id = status.has("id") ? status.get("id").getAsString() : null;
                    estados.add(new Estado(referencia(id), nome, List.copyOf(codigos)));
                }
            }
        }
        return estados;
    }
}
