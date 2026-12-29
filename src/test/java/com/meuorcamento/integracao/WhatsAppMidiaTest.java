package com.meuorcamento.integracao;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.net.URI;

class WhatsAppMidiaTest {
    @Test
    void aceitaSomenteOrigemMetaHttpsSemRedirecionamentoArbitrario() {
        assertTrue(
                WhatsAppMidia.urlPermitida(
                        URI.create(
                                "https://lookaside.fbsbx.com/whatsapp_business/attachments/123")));
        for (String url :
                java.util.List.of(
                        "http://lookaside.fbsbx.com/audio",
                        "https://fbsbx.com.evil.test/audio",
                        "https://localhost/audio",
                        "https://lookaside.fbsbx.com:8080/audio",
                        "https://user@lookaside.fbsbx.com/audio"))
            assertFalse(WhatsAppMidia.urlPermitida(URI.create(url)));
    }

    @Test
    void normalizaAudioDoWhatsApp() throws Exception {
        assertEquals("audio/ogg", WhatsAppMidia.normalizarMime("audio/ogg; codecs=opus"));
        assertEquals("audio/mpeg", WhatsAppMidia.normalizarMime("audio/mp3"));
        assertThrows(java.io.IOException.class, () -> WhatsAppMidia.normalizarMime("image/png"));
    }

    @Test
    void divideRespostasLongasSemUltrapassarLimiteDaMeta() {
        var partes = EnvioWhatsApp.dividir("a".repeat(8000));
        assertEquals(3, partes.size());
        assertEquals(8000, String.join("", partes).length());
        assertTrue(partes.stream().allMatch(s -> s.length() <= 3500));
    }
}
