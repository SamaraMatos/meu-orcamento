package com.meuorcamento.conversa;

import com.google.gson.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Leitura estrita: erro de SQL nunca é apresentado à IA como lista vazia. */
public record ContextoFinanceiro(
        List<Categoria> categorias,
        List<Gasto> gastos,
        List<Planejamento> planejamentos,
        BigDecimal orcamento,
        String mes) {
    public record Categoria(int id, String nome) {}

    public record Gasto(int id, String descricao, BigDecimal valor, int categoriaId) {}

    public record Planejamento(int id, String descricao, BigDecimal valor) {}

    public static ContextoFinanceiro carregar(Connection c) throws SQLException {
        List<Categoria> categorias = new ArrayList<>();
        List<Gasto> gastos = new ArrayList<>();
        List<Planejamento> planejamentos = new ArrayList<>();
        BigDecimal orcamento = BigDecimal.ZERO;
        String mes = null;
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT id,nome FROM categorias ORDER BY id")) {
            while (r.next()) categorias.add(new Categoria(r.getInt(1), r.getString(2)));
        }
        try (Statement s = c.createStatement();
                ResultSet r =
                        s.executeQuery(
                                "SELECT id,descricao,valor,categoria_id FROM gastos ORDER BY id")) {
            while (r.next())
                gastos.add(new Gasto(r.getInt(1), r.getString(2), r.getBigDecimal(3), r.getInt(4)));
        }
        try (Statement s = c.createStatement();
                ResultSet r =
                        s.executeQuery(
                                "SELECT id,descricao,valor_estimado FROM planejamentos WHERE"
                                        + " status='ativo' ORDER BY id")) {
            while (r.next())
                planejamentos.add(
                        new Planejamento(r.getInt(1), r.getString(2), r.getBigDecimal(3)));
        }
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT valor FROM orcamento WHERE id=1")) {
            if (r.next()) orcamento = r.getBigDecimal(1);
        }
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery("SELECT mes_ano FROM controle_mes WHERE id=1")) {
            if (r.next()) mes = r.getString(1);
        }
        return new ContextoFinanceiro(categorias, gastos, planejamentos, orcamento, mes);
    }

    public BigDecimal totalGastos() {
        return gastos.stream().map(Gasto::valor).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal totalPlanejado() {
        return planejamentos.stream()
                .map(Planejamento::valor)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public String categoria(int id) {
        return categorias.stream()
                .filter(c -> c.id() == id)
                .map(Categoria::nome)
                .findFirst()
                .orElse("Sem categoria");
    }

    public int outros() {
        return categorias.stream()
                .filter(c -> c.nome().equalsIgnoreCase("Outros"))
                .map(Categoria::id)
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Cadastre a categoria Outros antes de registrar gastos sem"
                                        + " categoria."));
    }

    public JsonObject paraIa() {
        JsonObject j = new Gson().toJsonTree(this).getAsJsonObject();
        LocalDate hoje = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        j.addProperty("dataHoje", hoje.toString());
        j.addProperty("diasRestantes", hoje.lengthOfMonth() - hoje.getDayOfMonth());
        j.addProperty("saldoReal", orcamento.subtract(totalGastos()));
        j.addProperty(
                "saldoProjetado", orcamento.subtract(totalGastos()).subtract(totalPlanejado()));
        return j;
    }

    public String resumo() {
        BigDecimal saldo = orcamento.subtract(totalGastos());
        StringBuilder b =
                new StringBuilder(
                        "Resumo do mês"
                                + (mes == null ? "" : " — " + mes)
                                + "\n\nOrçamento: R$ "
                                + dinheiro(orcamento)
                                + "\nTotal gasto: R$ "
                                + dinheiro(totalGastos())
                                + "\nQuantidade de gastos: "
                                + gastos.size());
        if (!gastos.isEmpty()) {
            b.append("\nMédia: R$ ")
                    .append(
                            dinheiro(
                                    totalGastos()
                                            .divide(
                                                    BigDecimal.valueOf(gastos.size()),
                                                    2,
                                                    java.math.RoundingMode.HALF_UP)));
            Gasto maior = gastos.stream().max(Comparator.comparing(Gasto::valor)).orElseThrow();
            b.append("\nMaior gasto: ")
                    .append(maior.descricao())
                    .append(" — R$ ")
                    .append(dinheiro(maior.valor()));
        }
        Map<Integer, BigDecimal> totais = new LinkedHashMap<>();
        gastos.forEach(g -> totais.merge(g.categoriaId(), g.valor(), BigDecimal::add));
        b.append("\n\nGastos por categoria:");
        totais.forEach((id, total) ->
                b.append("\n").append(categoria(id)).append(": R$ ").append(dinheiro(total)));
        b.append("\n\nSaldo real: R$ ").append(dinheiro(saldo));
        if (!planejamentos.isEmpty()) {
            b.append("\n\nPlanejamentos ativos:\n").append(listarPlanejamentos());
        }
        b.append("\nTotal planejado: R$ ")
                .append(dinheiro(totalPlanejado()))
                .append("\nSaldo projetado: R$ ")
                .append(dinheiro(saldo.subtract(totalPlanejado())))
                .append("\nPlanejamentos não são gastos realizados.");
        return b.toString();
    }

    public String listarGastos() {
        if (gastos.isEmpty()) return "Nenhum gasto cadastrado.";
        StringBuilder b = new StringBuilder("GASTOS CADASTRADOS\n");
        gastos.forEach(g ->
                b.append("\nID: ")
                        .append(g.id())
                        .append(" - ")
                        .append(g.descricao())
                        .append(" - R$ ")
                        .append(dinheiro(g.valor()))
                        .append(" (")
                        .append(categoria(g.categoriaId()))
                        .append(")"));
        return b.toString();
    }

    public String listarPlanejamentos() {
        if (planejamentos.isEmpty()) return "Nenhum planejamento ativo.";
        StringBuilder b = new StringBuilder();
        planejamentos.forEach(p ->
                b.append("ID: ")
                        .append(p.id())
                        .append(" - ")
                        .append(p.descricao())
                        .append(" - R$ ")
                        .append(dinheiro(p.valor()))
                        .append("\n"));
        return b.toString().strip();
    }

    public String listarCategorias() {
        StringBuilder b = new StringBuilder("CATEGORIAS\n");
        categorias.forEach(c -> b.append("\n").append(c.id()).append(" - ").append(c.nome()));
        return b.toString();
    }

    public static String dinheiro(BigDecimal v) {
        return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }
}
