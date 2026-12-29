package com.meuorcamento.webhook;

import com.google.gson.*;

import java.util.*;

/** Parsing JSON real: aceita espaços, escapes e várias mensagens no mesmo webhook. */
public record EventoWhatsApp(
        String id, String remetente, String tipo, String texto, String midiaId) {
    public static List<EventoWhatsApp> ler(String corpo, String telefoneId) {
        List<EventoWhatsApp> mensagens = new ArrayList<>();
        JsonObject raiz = JsonParser.parseString(corpo).getAsJsonObject();
        if (!raiz.has("entry")) return mensagens;
        for (JsonElement entry : raiz.getAsJsonArray("entry")) {
            for (JsonElement change : entry.getAsJsonObject().getAsJsonArray("changes")) {
                JsonObject valor = change.getAsJsonObject().getAsJsonObject("value");
                if (!valor.has("messages")) continue; // entrega/leitura não são mensagens novas
                if (!valor.has("metadata")
                        || !telefoneId.equals(
                                valor.getAsJsonObject("metadata")
                                        .get("phone_number_id")
                                        .getAsString())) {
                    System.err.println("Evento ignorado: numero comercial diferente ou metadata ausente; confira WHATSAPP_PHONE_NUMBER_ID.");
                    continue;
                }
                for (JsonElement item : valor.getAsJsonArray("messages")) {
                    JsonObject m = item.getAsJsonObject();
                    String tipo = m.get("type").getAsString();
                    String texto =
                            "text".equals(tipo)
                                    ? m.getAsJsonObject("text").get("body").getAsString()
                                    : "";
                    String midia =
                            "audio".equals(tipo)
                                    ? m.getAsJsonObject("audio").get("id").getAsString()
                                    : null;
                    mensagens.add(
                            new EventoWhatsApp(
                                    m.get("id").getAsString(),
                                    m.get("from").getAsString(),
                                    tipo,
                                    texto,
                                    midia));
                }
            }
        }
        return mensagens;
    }
}
