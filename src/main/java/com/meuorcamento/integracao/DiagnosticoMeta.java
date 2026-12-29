package com.meuorcamento.integracao;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.meuorcamento.webhook.AssinaturaWebhook;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Consulta de diagnóstico somente leitura. Nunca devolve tokens, URLs autenticadas ou segredo. */
public final class DiagnosticoMeta {
    private final HttpClient http;
    private final URI endpoint;

    public DiagnosticoMeta() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                URI.create("https://graph.facebook.com/v26.0/"));
    }

    DiagnosticoMeta(HttpClient http, URI endpoint) {
        this.http = http; this.endpoint = endpoint;
    }

    public List<String> consultar(String aplicativo, String segredo, String tokenWhatsApp) {
        List<String> linhas = new ArrayList<>();
        String chave = AssinaturaWebhook.normalizarSegredo(segredo);
        if (aplicativo == null || !aplicativo.matches("[0-9]+") || chave == null || chave.isBlank())
            return List.of("Meta diagnostico: App ID ou App Secret ausente/invalido.");
        String tokenAplicativo = aplicativo + "|" + chave;
        try {
            HttpResponse<String> app = buscar("./" + aplicativo + "?fields=id", tokenAplicativo);
            if (app.statusCode() != 200) {
                return List.of("Meta diagnostico: App Secret NAO VALIDADO pela Meta; aplicativo=" + aplicativo
                        + "; HTTP=" + app.statusCode() + "; codigo=" + codigoErro(app.body())
                        + ". Confira o App Secret e o App ID configurados.");
            }
            JsonObject dadosApp = JsonParser.parseString(app.body()).getAsJsonObject();
            if (!dadosApp.has("id") || !aplicativo.equals(dadosApp.get("id").getAsString()))
                return List.of("Meta diagnostico: resposta de aplicativo inesperada; nenhuma configuracao foi alterada.");
            linhas.add("Meta diagnostico: App Secret ACEITO pela Meta para aplicativo=" + aplicativo);
            if (tokenWhatsApp == null || tokenWhatsApp.isBlank()) {
                linhas.add("Meta diagnostico: token WhatsApp ausente.");
                return linhas;
            }
            // A API oficial exige input_token como parâmetro; a URL nunca é registrada.
            HttpResponse<String> token = buscar("./debug_token?input_token="
                    + URLEncoder.encode(tokenWhatsApp, StandardCharsets.UTF_8), tokenAplicativo);
            if (token.statusCode() != 200) {
                linhas.add("Meta diagnostico: nao foi possivel inspecionar o token WhatsApp; HTTP="
                        + token.statusCode() + "; codigo=" + codigoErro(token.body())
                        + ". O App Secret ja foi validado separadamente.");
                return linhas;
            }
            JsonObject dados = JsonParser.parseString(token.body()).getAsJsonObject().getAsJsonObject("data");
            boolean valido = dados != null && dados.has("is_valid") && dados.get("is_valid").getAsBoolean();
            String appToken = dados != null && dados.has("app_id") ? dados.get("app_id").getAsString() : "";
            if (!appToken.matches("[0-9]+")) appToken = "nao-informado";
            linhas.add("Meta diagnostico: token WhatsApp valido=" + valido + "; aplicativoDoToken="
                    + appToken + "; mesmoAplicativo=" + aplicativo.equals(appToken));
        } catch (Exception e) {
            // Exceções HTTP podem conter a URI com input_token. Nunca imprimir mensagem/stack trace.
            linhas.add("Meta diagnostico: consulta indisponivel; sem conclusao sobre as credenciais.");
        }
        return linhas;
    }

    private HttpResponse<String> buscar(String caminho, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(endpoint.resolve(caminho))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + token).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String codigoErro(String corpo) {
        try {
            JsonObject erro = JsonParser.parseString(corpo).getAsJsonObject().getAsJsonObject("error");
            return Integer.toString(erro.get("code").getAsInt());
        } catch (RuntimeException e) { return "nao-informado"; }
    }
}
