package com.meuorcamento.webhook;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

class EventoWhatsAppTest {
    private String evento(String mensagens) {
        return "{\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"123\"},\"messages\":"
                + mensagens
                + "}}]}]}";
    }

    @Test
    void extraiTextoEscapadoEAudioDoMesmoEvento() {
        String corpo =
                evento(
                        "[{\"id\":\"m1\",\"from\":\"5511\",\"type\":\"text\",\"text\":{\"body\":\"Café"
                            + " \\\"bom\\\" 15\\nCasa\"}},"
                            + "{\"id\":\"m2\",\"from\":\"5522\",\"type\":\"audio\",\"audio\":{\"id\":\"456\"}}]");
        var lista = EventoWhatsApp.ler(corpo, "123");
        assertEquals(2, lista.size());
        assertEquals("Café \"bom\" 15\nCasa", lista.getFirst().texto());
        assertEquals("456", lista.get(1).midiaId());
    }

    @Test
    void ignoraOutroTelefoneEEventosDeStatus() {
        assertTrue(EventoWhatsApp.ler(evento("[]"), "999").isEmpty());
        assertTrue(
                EventoWhatsApp.ler(
                                "{\"entry\":[{\"changes\":[{\"value\":{\"statuses\":[]}}]}]}",
                                "123")
                        .isEmpty());
    }

    @Test
    void verificaAssinaturaDaMetaAntesDeAceitarDados() throws Exception {
        byte[] corpo = "{\"entry\":[]}".getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(
                new SecretKeySpec(
                        "segredo-ficticio".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String assinatura = "sha256=" + HexFormat.of().formatHex(mac.doFinal(corpo));
        assertTrue(AssinaturaWebhook.validar(corpo, assinatura, "segredo-ficticio"));
        assertFalse(
                AssinaturaWebhook.validar(
                        "alterado".getBytes(StandardCharsets.UTF_8),
                        assinatura,
                        "segredo-ficticio"));
        assertFalse(AssinaturaWebhook.validar(corpo, assinatura, null));
        assertFalse(AssinaturaWebhook.validar(corpo, null, "segredo-ficticio"));
    }
}
