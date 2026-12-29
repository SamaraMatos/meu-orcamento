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
            String resposta = servico.processar(t, token);
            enviador.enviar(t.remetente(), resposta);
            fila.enviado(t.id());
        } catch (Exception e) {
            // Diagnóstico sem dados financeiros, telefones, tokens ou áudio.
            System.err.println(
                    "Falha no processamento da conversa: " + e.getClass().getSimpleName());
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
