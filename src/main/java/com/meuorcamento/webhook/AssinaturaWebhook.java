package com.meuorcamento.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class AssinaturaWebhook {
    private AssinaturaWebhook() {}

    public static boolean validar(byte[] corpo, String cabecalho, String segredo) {
        segredo = normalizarSegredo(segredo);
        cabecalho = cabecalho == null ? null : cabecalho.strip();
        if (segredo == null
                || segredo.isBlank()
                || cabecalho == null
                || !cabecalho.matches("sha256=[0-9a-fA-F]{64}")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] recebido = HexFormat.of().parseHex(cabecalho.substring(7));
            return MessageDigest.isEqual(mac.doFinal(corpo), recebido);
        } catch (Exception e) {
            return false;
        }
    }

    /** Remove somente a embalagem de cópia; não altera caracteres internos da chave. */
    public static String normalizarSegredo(String valor) {
        if (valor == null) return null;
        String limpo = valor.strip();
        if (limpo.length() >= 2 && ((limpo.startsWith("\"") && limpo.endsWith("\""))
                || (limpo.startsWith("'") && limpo.endsWith("'")))) {
            limpo = limpo.substring(1, limpo.length() - 1).strip();
        }
        return limpo;
    }

    public static String diagnosticoConfiguracao(String valor) {
        String limpo = normalizarSegredo(valor);
        boolean presente = limpo != null && !limpo.isBlank();
        boolean hexadecimal = presente && limpo.matches("[0-9a-fA-F]+");
        boolean normalizado = valor != null && !valor.equals(limpo);
        return "Configuracao da assinatura: segredo presente=" + presente
                + "; formato hexadecimal=" + hexadecimal
                + "; caracteres=" + (presente ? limpo.length() : 0)
                + "; espacos/aspas externos removidos=" + normalizado;
    }

    static boolean formatoCabecalhoValido(String cabecalho) {
        return cabecalho != null && cabecalho.strip().matches("sha256=[0-9a-fA-F]{64}");
    }
}
