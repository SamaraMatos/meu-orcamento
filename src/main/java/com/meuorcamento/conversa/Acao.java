package com.meuorcamento.conversa;

import java.math.BigDecimal;
import java.util.List;

/** Dados propostos pela IA. O executor valida tudo antes de usar SQL parametrizado. */
public record Acao(
        Tipo tipo,
        Integer id,
        String descricao,
        BigDecimal valor,
        Integer categoriaId,
        String nome) {
    public enum Tipo {
        GASTO,
        EDITAR_GASTO,
        EXCLUIR_GASTO,
        PLANEJAR,
        EDITAR_PLANEJAMENTO,
        FINALIZAR,
        ORCAMENTO,
        NOVO_MES,
        NOVA_CATEGORIA,
        EDITAR_CATEGORIA,
        SALDO,
        RESUMO,
        GASTOS,
        CATEGORIAS,
        PLANEJAMENTOS,
        MENU,
        RESPOSTA,
        CONFIRMAR,
        CANCELAR
    }

    public boolean exigeConfirmacao() {
        return tipo == Tipo.EXCLUIR_GASTO || tipo == Tipo.NOVO_MES;
    }

    public void validarFormato() {
        if (tipo == null) throw new IllegalArgumentException("Não entendi qual ação você deseja.");
        if (id != null && id <= 0)
            throw new IllegalArgumentException("Qual é o ID correto do registro?");
        if (categoriaId != null && categoriaId <= 0)
            throw new IllegalArgumentException("Não identifiquei uma categoria válida.");
        if (valor != null
                && (valor.signum() <= 0
                        || valor.stripTrailingZeros().scale() > 2
                        || valor.compareTo(new BigDecimal("999999999.99")) > 0))
            throw new IllegalArgumentException(
                    "Informe um valor positivo, até 999.999.999,99, com no máximo dois centavos"
                            + " decimais.");
        if (descricao != null && (descricao.isBlank() || descricao.length() > 300))
            throw new IllegalArgumentException(
                    "Qual é a descrição do gasto ou planejamento (até 300 caracteres)?");
        if (nome != null && (nome.isBlank() || nome.length() > 80))
            throw new IllegalArgumentException(
                    "Qual nome de categoria você quer usar (até 80 caracteres)?");
    }

    public record Decisao(
            boolean precisaEsclarecer,
            String pergunta,
            String transcricao,
            String resposta,
            List<Acao> acoes) {
        public void validar() {
            if (precisaEsclarecer) {
                if (pergunta == null || pergunta.isBlank() || pergunta.length() > 1000)
                    throw new IllegalArgumentException("Pode explicar melhor o que deseja fazer?");
                return;
            }
            if (acoes == null || acoes.isEmpty() || acoes.size() > 10)
                throw new IllegalArgumentException(
                        "Envie até dez ações por mensagem, com os respectivos valores.");
            for (Acao a : acoes) {
                if (a == null) throw new IllegalArgumentException("Não entendi uma das ações.");
                a.validarFormato();
            }
            if (acoes.size() > 1
                    && acoes.stream()
                            .anyMatch(a ->
                                    a.tipo == Tipo.CONFIRMAR
                                            || a.tipo == Tipo.CANCELAR
                                            || a.tipo == Tipo.NOVO_MES
                                            || a.tipo == Tipo.RESPOSTA))
                throw new IllegalArgumentException(
                        "Vamos tratar essa operação separadamente das demais.");
            if (acoes.stream().anyMatch(a -> a.tipo == Tipo.RESPOSTA)
                    && (resposta == null || resposta.isBlank() || resposta.length() > 3000))
                throw new IllegalArgumentException("Pode reformular sua pergunta financeira?");
        }
    }
}
