package com.meuorcamento.conversa;

import com.meuorcamento.infraestrutura.BancoDeDados;
import com.meuorcamento.webhook.EventoWhatsApp;

import java.sql.*;

/** Inbox e outbox duráveis. Repetir um evento nunca repete a gravação financeira. */
public class FilaConversa {
    public record Trabalho(
            String id,
            String remetente,
            String tipo,
            String texto,
            String midiaId,
            String resposta,
            int tentativas) {}

    public static Connection conectar() throws SQLException {
        Connection c = BancoDeDados.conectar();
        if (c == null) throw new SQLException("Banco indisponível.");
        return c;
    }

    public void preparar() throws SQLException {
        try (Connection c = conectar();
                Statement s = c.createStatement()) {
            s.execute(
                    """
                    CREATE TABLE IF NOT EXISTS conversa_fila (
                        sequencia BIGSERIAL UNIQUE, message_id TEXT PRIMARY KEY, remetente TEXT NOT NULL,
                        tipo TEXT NOT NULL, texto TEXT NOT NULL, midia_id TEXT,
                        estado TEXT NOT NULL DEFAULT 'pendente', resposta TEXT, tentativas INTEGER NOT NULL DEFAULT 0,
                        criada_em TIMESTAMPTZ NOT NULL DEFAULT now(), disponivel_em TIMESTAMPTZ NOT NULL DEFAULT now(),
                        iniciada_em TIMESTAMPTZ)
                    """);
            s.execute(
                    "CREATE INDEX IF NOT EXISTS conversa_fila_pendente ON conversa_fila(estado,"
                            + " sequencia)");
            s.execute(
                    """
                    CREATE TABLE IF NOT EXISTS conversa_estado (
                        remetente TEXT PRIMARY KEY, historico TEXT NOT NULL DEFAULT '[]', pendente TEXT,
                        atualizada_em TIMESTAMPTZ NOT NULL DEFAULT now())
                    """);
            s.execute(
                    """
                    CREATE TABLE IF NOT EXISTS planejamentos (
                        id SERIAL PRIMARY KEY, descricao TEXT NOT NULL,
                        valor_estimado DOUBLE PRECISION NOT NULL, status TEXT NOT NULL DEFAULT 'ativo')
                    """);
            try (PreparedStatement mes = c.prepareStatement(
                    "INSERT INTO controle_mes(id,mes_ano) VALUES(1,?) ON CONFLICT(id) DO NOTHING")) {
                mes.setString(1, java.time.YearMonth.now(java.time.ZoneId.of("America/Sao_Paulo")).toString());
                mes.executeUpdate();
            }
        }
    }

    public boolean receber(EventoWhatsApp e) throws SQLException {
        // A fila só é confirmada à Meta depois da persistência.
        try (Connection c = conectar();
                PreparedStatement s =
                        c.prepareStatement(
                                """
                                INSERT INTO conversa_fila(message_id, remetente, tipo, texto, midia_id)
                                SELECT ?, ?, ?, ?, ? WHERE NOT EXISTS
                                    (SELECT 1 FROM mensagens_processadas WHERE message_id = ?)
                                ON CONFLICT (message_id) DO NOTHING
                                """)) {
            s.setString(1, e.id());
            s.setString(2, e.remetente());
            s.setString(3, e.tipo());
            s.setString(4, e.texto());
            s.setString(5, e.midiaId());
            s.setString(6, e.id());
            return s.executeUpdate() > 0;
        }
    }

    public Trabalho proximo() throws SQLException {
        try (Connection c = conectar()) {
            c.setAutoCommit(false);
            try (PreparedStatement s =
                            c.prepareStatement(
                                    """
                                    SELECT f.* FROM conversa_fila f
                                    WHERE ((f.estado IN ('pendente','respondendo') AND f.disponivel_em <= now())
                                       OR (f.estado = 'processando' AND f.iniciada_em < now() - interval '5 minutes'))
                                      AND NOT EXISTS (SELECT 1 FROM conversa_fila anterior
                                        WHERE anterior.remetente=f.remetente AND anterior.sequencia < f.sequencia
                                          AND anterior.estado NOT IN ('concluida','falhou'))
                                    ORDER BY f.sequencia FOR UPDATE OF f SKIP LOCKED LIMIT 1
                                    """);
                    ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    c.rollback();
                    return null;
                }
                Trabalho t =
                        new Trabalho(
                                r.getString("message_id"),
                                r.getString("remetente"),
                                r.getString("tipo"),
                                r.getString("texto"),
                                r.getString("midia_id"),
                                r.getString("resposta"),
                                r.getInt("tentativas") + 1);
                try (PreparedStatement u =
                        c.prepareStatement(
                                """
                                UPDATE conversa_fila SET estado='processando', iniciada_em=now(), tentativas=tentativas+1
                                WHERE message_id=?
                                """)) {
                    u.setString(1, t.id());
                    u.executeUpdate();
                }
                c.commit();
                return t;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public void enviado(String id) throws SQLException {
        alterar(
                "UPDATE conversa_fila SET estado='concluida', texto='', midia_id=NULL WHERE"
                        + " message_id=?",
                id);
    }

    public void repetir(String id) throws SQLException {
        alterar(
                """
                UPDATE conversa_fila SET estado=CASE WHEN resposta IS NULL THEN 'pendente' ELSE 'respondendo' END,
                    disponivel_em=now()+interval '30 seconds' WHERE message_id=?
                """,
                id);
    }

    public void desistir(String id) throws SQLException {
        alterar(
                "UPDATE conversa_fila SET estado='falhou', texto='', midia_id=NULL WHERE"
                        + " message_id=?",
                id);
    }

    private void alterar(String sql, String id) throws SQLException {
        try (Connection c = conectar();
                PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, id);
            s.executeUpdate();
        }
    }

    public static void gravarResposta(Connection c, String id, String resposta)
            throws SQLException {
        // Compat?vel com a deduplica??o antiga caso seja necess?rio voltar uma vers?o.
        try (PreparedStatement antiga = c.prepareStatement(
                "INSERT INTO mensagens_processadas(message_id) VALUES(?) ON CONFLICT(message_id) DO NOTHING")) {
            antiga.setString(1, id);
            antiga.executeUpdate();
        }

        try (PreparedStatement s =
                c.prepareStatement(
                        "UPDATE conversa_fila SET resposta=?, estado='processando',"
                                + " iniciada_em=now() WHERE message_id=?")) {
            s.setString(1, resposta);
            s.setString(2, id);
            s.executeUpdate();
        }
    }

    public void limparAntigos() throws SQLException {
        try (Connection c = conectar();
                Statement s = c.createStatement()) {
            // Manter IDs de deduplicação; remover conteúdo pessoal antigo.
            s.executeUpdate(
                    "UPDATE conversa_fila SET resposta=NULL WHERE estado IN ('concluida','falhou')"
                            + " AND criada_em < now()-interval '7 days' AND resposta IS NOT NULL");
            s.executeUpdate(
                    "DELETE FROM conversa_estado WHERE atualizada_em < now()-interval '1 day'");
        }
    }
}
