package com.meuorcamento.infraestrutura;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public class BancoDeDados {

        private static final String DATABASE_URL = System.getenv("DATABASE_URL");

        public static Connection conectar() {

                try {

                        if (DATABASE_URL == null
                                        || DATABASE_URL.isBlank()) {

                                System.out.println(
                                                "DATABASE_URL não encontrada.");

                                return null;
                        }

                        ConfiguracaoPostgres configuracao = ConfiguracaoPostgres.ler(DATABASE_URL);
                        Class.forName("org.postgresql.Driver");
                        Connection conexao = DriverManager.getConnection(
                                configuracao.jdbcUrl(), configuracao.propriedades());

                        return conexao;

                } catch (Exception e) {

                        System.out.println(
                                        "Erro ao conectar ao banco de dados.");

                        System.err.println("Falha JDBC: " + diagnosticoSeguro(e));

                        return null;
                }
        }

        public static String diagnosticoSeguro(Throwable erro) {
                String estado = "nao-informado";
                String categoria = "conexao ou configuracao";
                for (Throwable causa = erro; causa != null; causa = causa.getCause()) {
                        if (causa instanceof java.sql.SQLException sql && sql.getSQLState() != null
                                && sql.getSQLState().matches("[A-Z0-9]{5}")) estado = sql.getSQLState();
                        String mensagem = causa.getMessage() == null ? "" : causa.getMessage().toLowerCase(java.util.Locale.ROOT);
                        if (mensagem.contains("unsupported startup parameter")) categoria = "parametro de inicializacao recusado pelo pooler";
                        else if (mensagem.contains("password authentication failed")) categoria = "credenciais recusadas";
                        else if (mensagem.contains("too many connections")) categoria = "limite de conexoes";
                        else if (causa instanceof java.net.UnknownHostException) categoria = "resolucao de DNS";
                        else if (causa instanceof java.net.SocketTimeoutException) categoria = "tempo de conexao esgotado";
                }
                return "SQLState=" + estado + "; categoria=" + categoria;
        }

        public static void criarTabela() {
                try { criarTabelaEstrita(); }
                catch (java.sql.SQLException e) { System.err.println("N?o foi poss?vel preparar as tabelas."); }
        }

        public static void criarTabelaEstrita() throws java.sql.SQLException {

                String sqlCategorias = """
                                CREATE TABLE IF NOT EXISTS categorias (
                                id SERIAL PRIMARY KEY,
                                nome TEXT NOT NULL UNIQUE
                                )
                                """;

                String sqlCategoriasPadrao = """
                                INSERT INTO categorias (nome)
                                VALUES ('Mercado'),
                                        ('Saúde'),
                                        ('Lazer'),
                                        ('Casa'),
                                        ('Transporte'),
                                        ('Outros')
                                ON CONFLICT (nome) DO NOTHING
                                """;

                String sqlAdicionarCategoriaGastos = """
                                ALTER TABLE gastos
                                ADD COLUMN IF NOT EXISTS categoria_id INTEGER
                                """;

                String sqlCategoriaGastosAntigos = """
                                UPDATE gastos
                                SET categoria_id = (
                                SELECT id
                                FROM categorias
                                WHERE nome = 'Outros'
                                )
                                WHERE categoria_id IS NULL
                                """;

                String sqlCategoriaObrigatoria = """
                                ALTER TABLE gastos
                                ALTER COLUMN categoria_id SET NOT NULL
                                """;

                String sqlRelacionarCategoriaGasto = """
                                DO $$
                                BEGIN
                                        IF NOT EXISTS (
                                        SELECT 1
                                        FROM pg_constraint
                                        WHERE conname = 'fk_gastos_categoria'
                                        ) THEN
                                        ALTER TABLE gastos
                                        ADD CONSTRAINT fk_gastos_categoria
                                        FOREIGN KEY (categoria_id)
                                        REFERENCES categorias(id);
                                        END IF;
                                END $$;
                                """;

                String sqlGastos = """
                                CREATE TABLE IF NOT EXISTS gastos (
                                        id SERIAL PRIMARY KEY,
                                        descricao TEXT NOT NULL,
                                        valor DOUBLE PRECISION NOT NULL
                                )
                                """;

                String sqlOrcamento = """
                                CREATE TABLE IF NOT EXISTS orcamento (
                                        id INTEGER PRIMARY KEY,
                                        valor DOUBLE PRECISION NOT NULL
                                )
                                """;

                String sqlHistoricoGastos = """
                                CREATE TABLE IF NOT EXISTS historico_gastos (
                                        id SERIAL PRIMARY KEY,
                                        mes_ano TEXT NOT NULL,
                                        descricao TEXT NOT NULL,
                                        valor DOUBLE PRECISION NOT NULL
                                )
                                """;
                String sqlAdicionarCategoriaHistorico = """
                                ALTER TABLE historico_gastos
                                ADD COLUMN IF NOT EXISTS categoria_id INTEGER
                                """;

                String sqlCategoriaHistoricoAntigos = """
                                UPDATE historico_gastos
                                SET categoria_id = (
                                SELECT id
                                FROM categorias
                                WHERE nome = 'Outros'
                                )
                                WHERE categoria_id IS NULL
                                """;

                String sqlCategoriaHistoricoObrigatoria = """
                                ALTER TABLE historico_gastos
                                ALTER COLUMN categoria_id SET NOT NULL
                                """;

                String sqlRelacionarCategoriaHistorico = """
                                DO $$
                                BEGIN
                                IF NOT EXISTS (
                                SELECT 1
                                FROM pg_constraint
                                WHERE conname = 'fk_historico_gastos_categoria'
                                ) THEN
                                ALTER TABLE historico_gastos
                                ADD CONSTRAINT fk_historico_gastos_categoria
                                FOREIGN KEY (categoria_id)
                                REFERENCES categorias(id);
                                END IF;
                                END $$;
                                """;

                String sqlHistoricoOrcamentos = """
                                CREATE TABLE IF NOT EXISTS historico_orcamentos (
                                        mes_ano TEXT PRIMARY KEY,
                                        valor DOUBLE PRECISION NOT NULL
                                )
                                """;

                String sqlControleMes = """
                                CREATE TABLE IF NOT EXISTS controle_mes (
                                        id INTEGER PRIMARY KEY,
                                        mes_ano TEXT NOT NULL
                                )
                                """;

                String sqlMensagensProcessadas = """
                                CREATE TABLE IF NOT EXISTS mensagens_processadas (
                                        message_id TEXT PRIMARY KEY,
                                        processada_em TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                                )
                                """;

                try (Connection conexao = conectar();
                                Statement statement = conexao.createStatement()) {

                        statement.setQueryTimeout(20);
                        statement.execute(sqlCategorias);
                        statement.execute(sqlCategoriasPadrao);
                        statement.execute(sqlGastos);
                        statement.execute(sqlAdicionarCategoriaGastos);
                        statement.execute(sqlCategoriaGastosAntigos);
                        statement.execute(sqlCategoriaObrigatoria);
                        statement.execute(sqlRelacionarCategoriaGasto);
                        statement.execute(sqlOrcamento);
                        statement.execute(sqlHistoricoGastos);
                        statement.execute(sqlAdicionarCategoriaHistorico);
                        statement.execute(sqlCategoriaHistoricoAntigos);
                        statement.execute(sqlCategoriaHistoricoObrigatoria);
                        statement.execute(sqlRelacionarCategoriaHistorico);
                        statement.execute(sqlHistoricoOrcamentos);
                        statement.execute(sqlControleMes);
                        statement.execute(sqlMensagensProcessadas);
                        System.out.println(
                                        "Tabelas criadas com sucesso!");

                } catch (Exception e) {
                        throw new java.sql.SQLException("N?o foi poss?vel preparar as tabelas.", e);
                }
        }
}
