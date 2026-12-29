package com.meuorcamento.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class AssinaturaWebhook {
    private AssinaturaWebhook() {}

    public static boolean validar(byte[] corpo, String cabecalho, String segredo) {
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
}
