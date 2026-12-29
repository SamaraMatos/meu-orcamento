package com.meuorcamento.integracao;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EntregaWhatsAppTest {
    private String evento(String status) {
        return "{\"entry\":[{\"changes\":[{\"value\":{\"metadata\":{\"phone_number_id\":\"123\"},\"statuses\":["+status+"]}}]}]}";
    }
    @Test void extraiEntregueSemTratarComoMensagemNova() {
        var r = EntregaWhatsApp.ler(evento("{\"id\":\"wamid.ficticio\",\"status\":\"delivered\",\"recipient_id\":\"5500000000001\"}"), "123");
        assertEquals(1, r.size()); assertEquals("delivered", r.getFirst().status());
        assertEquals(EntregaWhatsApp.referencia("wamid.ficticio"), r.getFirst().referencia());
        assertFalse(r.toString().contains("5500000000001")); assertFalse(r.toString().contains("wamid.ficticio"));
    }
    @Test void preservaCodigoDeFalhaSemExporDetalhesLivres() {
        var r = EntregaWhatsApp.ler(evento("{\"id\":\"wamid.ficticio\",\"status\":\"failed\",\"errors\":[{\"code\":131026,\"message\":\"conteudo-privado\"}]}"), "123");
        assertEquals("failed", r.getFirst().status()); assertEquals(java.util.List.of(131026), r.getFirst().codigos());
        assertFalse(r.toString().contains("conteudo-privado"));
    }
    @Test void statusDeOutroNumeroComercialEhIgnorado() {
        assertTrue(EntregaWhatsApp.ler(evento("{\"id\":\"ficticio\",\"status\":\"sent\"}"), "999").isEmpty());
    }
    @Test void statusArbitrarioNaoEhCopiadoParaLogs() {
        var r = EntregaWhatsApp.ler(evento("{\"id\":\"ficticio\",\"status\":\"texto-privado\"}"), "123");
        assertEquals("desconhecido", r.getFirst().status()); assertFalse(r.toString().contains("texto-privado"));
    }
}
