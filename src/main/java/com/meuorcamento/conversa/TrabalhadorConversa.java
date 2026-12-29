package com.meuorcamento.conversa;

import java.time.*;
import java.util.concurrent.*;

public class TrabalhadorConversa {
    @FunctionalInterface
    public interface Enviador {
        void enviar(String numero, String texto) throws Exception;
    }

    private final FilaConversa fila = new FilaConversa();
    private final ServicoConversa servico = new ServicoConversa();
    private final Enviador enviador;
    private final String token;
    private Instant ultimaLimpeza = Instant.EPOCH;
    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "conversa-whatsapp");
                t.setDaemon(true);
                return t;
            });

    public TrabalhadorConversa(String token, Enviador enviador) {
        this.token = token;
        this.enviador = enviador;
    }

    public void iniciar() {
        executor.scheduleWithFixedDelay(this::rodar, 0, 2, TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> executor.shutdown()));
    }

    private void rodar() {
        FilaConversa.Trabalho t = null;
        try {
            if (ultimaLimpeza.isBefore(Instant.now().minus(Duration.ofHours(1)))) {
                fila.limparAntigos();
                ultimaLimpeza = Instant.now();
            }
            t = fila.proximo();
            if (t == null) return;
            System.out.println("Fila: processando tipo=" + (t.tipo().equals("audio") ? "audio" : "texto/outro")
                    + "; tentativa=" + t.tentativas());
            if (t.tipo().equals("audio") && t.tentativas() == 1 && t.resposta() == null) {
                System.out.println("Fila: enviando aviso de recebimento do audio.");
                enviador.enviar(t.remetente(), "Recebi sua mensagem de voz. Vou interpretar seu pedido agora.");
            }
            String resposta = servico.processar(t, token);
            System.out.println("Fila: resultado pronto; caracteres=" + resposta.length() + "; enviando resultado.");
            enviador.enviar(t.remetente(), resposta);
            fila.enviado(t.id());
            System.out.println("Fila: resultado aceito pela Meta; entrega sera confirmada por webhook.");
        } catch (Exception e) {
            // Diagnóstico sem dados financeiros, telefones, tokens ou áudio.
            if (e instanceof com.meuorcamento.integracao.FalhaIntegracao api) {
                System.err.println("Falha na integracao: servico=" + api.servico() + "; HTTP=" + api.status());
            } else {
                System.err.println("Falha no processamento da conversa: " + e.getClass().getSimpleName());
            }
            if (t != null) {
                try {
                    if (t.tentativas() >= 5) {
                        if (t.resposta() == null) {
                            servico.registrarFalha(t);
                            // Uma última tentativa envia o erro persistido, sem repetir nenhuma
                            // ação.
                            fila.repetir(t.id());
                        } else fila.desistir(t.id());
                    } else fila.repetir(t.id());
                } catch (Exception falha) {
                    System.err.println(
                            "Banco indisponível; a fila será retomada após recuperação.");
                }
            }
        }
    }
}
