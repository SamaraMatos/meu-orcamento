package com.meuorcamento.webhook;

import com.meuorcamento.infraestrutura.BancoDeDados;
import com.meuorcamento.integracao.EntregaWhatsApp;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Recepção testável sem banco ou credenciais reais, com diagnóstico sem conteúdo pessoal. */
public final class RecepcaoWebhook implements HttpHandler {
    @FunctionalInterface public interface Recebedor {
        boolean receber(EventoWhatsApp evento) throws SQLException;
    }
    private final BooleanSupplier pronto;
    private final String segredo, telefone;
    private final Predicate<String> autorizado;
    private final Recebedor recebedor;

    public RecepcaoWebhook(BooleanSupplier pronto, String segredo, String telefone,
            Predicate<String> autorizado, Recebedor recebedor) {
        this.pronto = pronto; this.segredo = segredo; this.telefone = telefone;
        this.autorizado = autorizado; this.recebedor = recebedor;
    }

    @Override public void handle(HttpExchange exchange) throws IOException {
        System.out.println("Webhook POST recebido.");
        if (!pronto.getAsBoolean()) {
            System.err.println("Webhook adiado: inicializacao pendente.");
            responder(exchange, 503, "INITIALIZING"); return;
        }
        byte[] corpo = exchange.getRequestBody().readNBytes(1024 * 1024 + 1);
        if (corpo.length > 1024 * 1024) {
            System.err.println("Webhook rejeitado: tamanho excedido.");
            responder(exchange, 413, "PAYLOAD_TOO_LARGE"); return;
        }
        String assinatura = exchange.getRequestHeaders().getFirst("X-Hub-Signature-256");
        if (!AssinaturaWebhook.validar(corpo, assinatura, segredo)) {
            System.err.println(assinatura == null
                    ? "Webhook rejeitado: assinatura ausente."
                    : !AssinaturaWebhook.formatoCabecalhoValido(assinatura)
                        ? "Webhook rejeitado: cabecalho de assinatura em formato inesperado."
                        : "Webhook rejeitado: HMAC nao confere com o segredo configurado; confirme se a chave pertence ao aplicativo remetente.");
            responder(exchange, 401, "INVALID_SIGNATURE"); return;
        }
        List<EventoWhatsApp> eventos;
        try {
            String json = new String(corpo, StandardCharsets.UTF_8);
            eventos = EventoWhatsApp.ler(json, telefone);
            for (EntregaWhatsApp.Estado entrega : EntregaWhatsApp.ler(json, telefone)) {
                String linha = "WhatsApp entrega: ref=" + entrega.referencia()
                        + "; status=" + entrega.status() + "; codigos=" + entrega.codigos();
                if (entrega.status().equals("failed")) System.err.println(linha);
                else System.out.println(linha);
            }
        } catch (RuntimeException e) {
            System.err.println("Webhook rejeitado: estrutura JSON inesperada.");
            responder(exchange, 400, "INVALID_JSON"); return;
        }
        System.out.println("Webhook validado: mensagens identificadas=" + eventos.size());
        try {
            for (EventoWhatsApp evento : eventos) {
                if (!autorizado.test(evento.remetente())) {
                    System.err.println("Mensagem ignorada: remetente nao autorizado."); continue;
                }
                if (evento.id() == null || evento.id().isBlank()) {
                    System.err.println("Mensagem ignorada: ID ausente."); continue;
                }
                String tipo = List.of("text", "audio").contains(evento.tipo()) ? evento.tipo() : "outro";
                boolean nova = recebedor.receber(evento);
                System.out.println("Mensagem tipo=" + tipo + ": "
                        + (nova ? "salva na fila." : "duplicata ignorada."));
            }
            responder(exchange, 200, "EVENT_RECEIVED");
        } catch (SQLException e) {
            System.err.println("Falha ao persistir evento: " + BancoDeDados.diagnosticoSeguro(e));
            responder(exchange, 503, "DATABASE_UNAVAILABLE");
        }
    }

    private static void responder(HttpExchange exchange, int status, String texto) throws IOException {
        byte[] bytes = texto.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var saida = exchange.getResponseBody()) { saida.write(bytes); }
        finally { exchange.close(); }
    }
}
