package com.meuorcamento.integracao;

import java.io.IOException;

/** Somente metadados seguros de diagnóstico, sem corpo de resposta ou credenciais. */
public final class FalhaIntegracao extends IOException {
    private final String servico;
    private final int status;
    public FalhaIntegracao(String servico, int status) {
        super("Falha em " + servico + " (HTTP " + status + ").");
        this.servico = servico; this.status = status;
    }
    public String servico() { return servico; }
    public int status() { return status; }
}
