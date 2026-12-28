package io.github.nhdinhdev03.apistudio.profiler;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqlNormalizerTest {

    @Test
    void normalizesLiteralsCommentsAndInClauses() {
        String sql = "/* comment */ SELECT * FROM dbo.order_items WHERE order_id = 42 AND status = 'PAID' AND code IN (1, 2, 3) -- tail";
        String normalized = SqlNormalizer.normalize(sql);

        assertThat(normalized).isEqualTo("SELECT * FROM dbo.order_items WHERE order_id = ? AND status = ? AND code IN (?)");
        assertThat(SqlNormalizer.extractOperation(sql)).isEqualTo("SELECT");
        assertThat(SqlNormalizer.extractTableName(sql, "SELECT")).isEqualTo("order_items");
    }

    @Test
    void handlesEscapedSingleQuotesAndBackslashQuotes() {
        String sql = "SELECT * FROM users WHERE last_name = 'O''Reilly' AND note = 'don\\'t break -- keep' AND active = true";
        String normalized = SqlNormalizer.normalize(sql);

        assertThat(normalized).isEqualTo("SELECT * FROM users WHERE last_name = ? AND note = ? AND active = true");
        String cleaned = SqlNormalizer.cleanDisplay(sql);
        assertThat(cleaned).contains("'don\\'t break -- keep'");
    }

    @Test
    void handlesPostgresDollarQuotingAndNestedBlockComments() {
        String sql = "/* outer /* inner */ still comment */ SELECT $$hello -- not comment ?$$, $tag$body with 'quote' and ?$tag$ FROM docs WHERE id = $1::uuid";
        String normalized = SqlNormalizer.normalize(sql);

        assertThat(normalized).isEqualTo("SELECT ?, ? FROM docs WHERE id = ?::uuid");
        assertThat(SqlNormalizer.cleanDisplay(sql))
                .contains("$$hello -- not comment ?$$")
                .contains("$tag$body with 'quote' and ?$tag$");
        assertThat(SqlNormalizer.findPlaceholderPositions(sql)).isEmpty();
    }

    @Test
    void preservesDoubleDashInsideStringLiteralsWhileStrippingLineComments() {
        String sql = "SELECT * FROM notes WHERE label = 'a -- b' -- real comment\nAND status = 'ok'";
        String cleaned = SqlNormalizer.cleanDisplay(sql);

        assertThat(cleaned).isEqualTo("SELECT * FROM notes WHERE label = 'a -- b' AND status = 'ok'");
    }

    @Test
    void normalizesNumericHexScientificLeadingDotAndSignedLiterals() {
        String sql = "SELECT * FROM metrics WHERE flags = 0xFF AND delta = -42 AND offset_val = +7 AND ratio = 1.5e-3 AND frac = .25 AND count = 100";
        String normalized = SqlNormalizer.normalize(sql);

        assertThat(normalized)
                .isEqualTo("SELECT * FROM metrics WHERE flags = ? AND delta = ? AND offset_val = ? AND ratio = ? AND frac = ? AND count = ?");
        assertThat(SqlNormalizer.normalize("SELECT a - 5 FROM t")).isEqualTo("SELECT a - ? FROM t");
    }

    @Test
    void collapsesPostgresCastsTuplesAnyArrayAndMultiRowValues() {
        assertThat(SqlNormalizer.normalize("SELECT * FROM users WHERE id IN ($1::uuid, $2::uuid, $3::uuid)"))
                .isEqualTo("SELECT * FROM users WHERE id IN (?)");

        assertThat(SqlNormalizer.normalize("SELECT * FROM items WHERE (tenant_id, sku) IN ((1, 'A'), (2, 'B'), (3, 'C'))"))
                .isEqualTo("SELECT * FROM items WHERE (tenant_id, sku) IN (?)");

        assertThat(SqlNormalizer.normalize("SELECT * FROM tags WHERE id = ANY(ARRAY[1, 2, 3, 4])"))
                .isEqualTo("SELECT * FROM tags WHERE id = ANY(ARRAY[?])");

        assertThat(SqlNormalizer.normalize("INSERT INTO order_items (order_id, sku) VALUES (1, 'A'), (2, 'B'), (3, 'C')"))
                .isEqualTo("INSERT INTO order_items(order_id, sku) VALUES (?, ?)");
    }

    @Test
    void handlesWritableCtesAndParenthesizedSetOperations() {
        String insertCte = "WITH src AS (SELECT id FROM pending) INSERT INTO archive (id) SELECT id FROM src";
        assertThat(SqlNormalizer.extractOperation(insertCte)).isEqualTo("INSERT");
        assertThat(SqlNormalizer.extractTableName(insertCte, "INSERT")).isEqualTo("archive");

        String updateCte = "WITH upd AS MATERIALIZED (SELECT id FROM items) UPDATE ONLY public.products SET stock = 0 FROM upd WHERE products.id = upd.id";
        assertThat(SqlNormalizer.extractOperation(updateCte)).isEqualTo("UPDATE");
        assertThat(SqlNormalizer.extractTableName(updateCte, "UPDATE")).isEqualTo("products");

        String deleteCte = "WITH RECURSIVE tree AS (SELECT id FROM nodes) DELETE FROM ONLY tree_nodes WHERE id IN (SELECT id FROM tree)";
        assertThat(SqlNormalizer.extractOperation(deleteCte)).isEqualTo("DELETE");
        assertThat(SqlNormalizer.extractTableName(deleteCte, "DELETE")).isEqualTo("tree_nodes");

        String unionSql = "(SELECT id FROM orders WHERE id = 1) UNION (SELECT id FROM archived_orders WHERE id = 2)";
        assertThat(SqlNormalizer.extractOperation(unionSql)).isEqualTo("SELECT");
        assertThat(SqlNormalizer.extractTableName(unionSql, "SELECT")).isEqualTo("orders");
    }

    @Test
    void ignoresFromInsideExtractTrimAndSubstringAndHandlesQuotedAndOnlyTables() {
        String extractSql = "SELECT EXTRACT(YEAR FROM created_at), TRIM(BOTH 'x' FROM code), SUBSTRING(name FROM 1 FOR 3) FROM ONLY \"public\".\"invoices\" WHERE id = 1";
        assertThat(SqlNormalizer.extractTableName(extractSql, "SELECT")).isEqualTo("invoices");

        assertThat(SqlNormalizer.extractTableName("INSERT INTO \"orders\" (id) VALUES (1)", "INSERT")).isEqualTo("orders");
        assertThat(SqlNormalizer.extractTableName("UPDATE `catalog`.`products` SET stock = 9 WHERE id = 1", "UPDATE")).isEqualTo("products");
        assertThat(SqlNormalizer.extractTableName("UPDATE ONLY public.products SET stock = 9 WHERE id = 1", "UPDATE")).isEqualTo("products");
        assertThat(SqlNormalizer.extractTableName("DELETE FROM [dbo].[order_items] WHERE id = 5", "DELETE")).isEqualTo("order_items");
        assertThat(SqlNormalizer.extractOperation("CREATE TABLE foo (id INT)")).isEqualTo("DDL");
    }

    @Test
    void findPlaceholderPositionsSkipsLiteralsCommentsIdentifiersAndPostgresJsonbOperator() {
        String sql = "SELECT '?' AS q, \"col?\" FROM items WHERE meta ?? 'k' -- ?\n/* ? */ AND id = ? AND status = ?";
        List<Integer> positions = SqlNormalizer.findPlaceholderPositions(sql);

        assertThat(positions).hasSize(2);
        assertThat(sql.charAt(positions.get(0))).isEqualTo('?');
        assertThat(sql.charAt(positions.get(1))).isEqualTo('?');
        assertThat(positions.get(0)).isEqualTo(sql.indexOf("id = ?") + 5);
        assertThat(positions.get(1)).isEqualTo(sql.lastIndexOf('?'));
        assertThat(SqlNormalizer.findPlaceholderPositions(null)).isEmpty();
        assertThat(SqlNormalizer.findPlaceholderPositions("")).isEmpty();
    }

    @Test
    void handlesBlankAndNullInputsGracefully() {
        assertThat(SqlNormalizer.normalize(null)).isEmpty();
        assertThat(SqlNormalizer.normalize("   -- only comment")).isEmpty();
        assertThat(SqlNormalizer.cleanDisplay(null)).isEmpty();
        assertThat(SqlNormalizer.extractOperation("   ")).isEqualTo("OTHER");
        assertThat(SqlNormalizer.extractTableName("", "SELECT")).isEqualTo("unknown");
    }
}
