package com.meuorcamento.webhook;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssinaturaWebhookTest {
    // Vetor de interoperabilidade HMAC-SHA256 publicado no RFC 4231, caso 2.
    private static final byte[] CORPO = "what do ya want for nothing?".getBytes(StandardCharsets.UTF_8);
    private static final String ASSINATURA = "sha256=5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843";

    @Test void correspondeAoVetorPadraoSemGerarAssinaturaComOMesmoCodigo() {
        assertTrue(AssinaturaWebhook.validar(CORPO, ASSINATURA, "Jefe"));
    }
    @Test void aceitaEspacosExternosAcidentaisNaConfiguracao() {
        assertTrue(AssinaturaWebhook.validar(CORPO, ASSINATURA, "  Jefe\r\n"));
    }
    @Test void aceitaAspasDeCopiaMasNaoMudaChaveInterna() {
        assertTrue(AssinaturaWebhook.validar(CORPO, ASSINATURA, " \"Jefe\" "));
        assertTrue(AssinaturaWebhook.validar(CORPO, ASSINATURA, "'Jefe'"));
        assertFalse(AssinaturaWebhook.validar(CORPO, ASSINATURA, "Je fe"));
    }
    @Test void chaveErradaContinuaBloqueada() {
        assertFalse(AssinaturaWebhook.validar(CORPO, ASSINATURA, "outra-chave"));
        assertFalse(AssinaturaWebhook.validar(CORPO, ASSINATURA, "\" \""));
    }
    @Test void corpoModificadoContinuaBloqueadoSemNormalizarJson() {
        assertFalse(AssinaturaWebhook.validar("what do ya want for nothing? ".getBytes(StandardCharsets.UTF_8), ASSINATURA, "Jefe"));
    }
    @Test void cabecalhoAceitaEspacoHttpExternoMasNaoAssinaturaIncompleta() {
        assertTrue(AssinaturaWebhook.validar(CORPO, " "+ASSINATURA+" ", "Jefe"));
        assertFalse(AssinaturaWebhook.formatoCabecalhoValido("sha256=1234"));
        assertFalse(AssinaturaWebhook.formatoCabecalhoValido(null));
    }
    @Test void diagnosticoNaoExibeChaveNemAssinatura() {
        String chave = "0123456789abcdef0123456789abcdef";
        String diagnostico = AssinaturaWebhook.diagnosticoConfiguracao(" \""+chave+"\" ");
        assertTrue(diagnostico.contains("formato hexadecimal=true"));
        assertTrue(diagnostico.contains("caracteres=32"));
        assertTrue(diagnostico.contains("removidos=true"));
        assertFalse(diagnostico.contains(chave));
        assertFalse(diagnostico.contains(ASSINATURA));
    }
}
