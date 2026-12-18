package org.dromara.autotable.strategy.oceanbase;

import org.dromara.autotable.core.converter.DatabaseTypeAndLength;
import org.dromara.autotable.core.dynamicds.DataSourceManager;
import org.dromara.autotable.core.strategy.ColumnMetadata;
import org.dromara.autotable.core.strategy.DefaultTableMetadata;
import org.dromara.autotable.core.strategy.IStrategy;
import org.dromara.autotable.core.strategy.IndexMetadata;
import org.dromara.autotable.annotation.enums.IndexSortTypeEnum;
import org.dromara.autotable.annotation.enums.IndexTypeEnum;
import org.dromara.autotable.strategy.oracle.OracleCompareTableInfo;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 可选的集成测试，仅当提供真实的 OceanBase Oracle 模式连接信息时执行。
 *
 * <p>通过以下环境变量启用：
 * <ul>
 *     <li>{@code OCEANBASE_TEST_URL}：例如 {@code jdbc:oceanbase://127.0.0.1:2881/ORCL}</li>
 *     <li>{@code OCEANBASE_TEST_USER}</li>
 *     <li>{@code OCEANBASE_TEST_PASSWORD}</li>
 *     <li>{@code OCEANBASE_TEST_SCHEMA}：可选，默认取用户名大写</li>
 * </ul>
 */
class OceanBaseStrategyIntegrationTest {

    /**
     * 覆盖建表、元数据读取、结构比对与增量修改的完整链路。
     */
    @Test
    void createsReadsAndUpdatesIsolatedTable() throws Exception {
        String url = System.getenv("OCEANBASE_TEST_URL");
        String user = System.getenv("OCEANBASE_TEST_USER");
        String password = System.getenv("OCEANBASE_TEST_PASSWORD");
        Assumptions.assumeTrue(hasText(url) && hasText(user) && password != null,
                "未配置 OceanBase 集成测试环境，跳过");

        Class.forName("com.oceanbase.jdbc.Driver");
        String schema = valueOrDefault(System.getenv("OCEANBASE_TEST_SCHEMA"), user).toUpperCase(Locale.ROOT);
        String tableName = "at_ob_it_" + Long.toUnsignedString(System.nanoTime(), 36);
        DriverDataSource dataSource = new DriverDataSource(url, user, password);
        boolean created = false;

        OceanBaseStrategy strategy = new OceanBaseStrategy();
        IStrategy.setCurrentStrategy(strategy);
        DataSourceManager.setDataSource(dataSource);
        try {
            DefaultTableMetadata table = metadata(schema, tableName, 64, "OceanBase AutoTable integration");
            strategy.executeSql(table, strategy.createTable(table));
            created = true;

            assertFalse(strategy.checkTableNotExist(schema, tableName), "建表后应能查到表");
            assertTrue(strategy.listAllTables(schema).stream().anyMatch(tableName::equalsIgnoreCase));

            OracleCompareTableInfo unchanged = strategy.compareTable(table);
            assertFalse(unchanged.needModify(), unchanged.validateFailedMessage());

            DefaultTableMetadata updated = metadata(schema, tableName, 128, "OceanBase AutoTable updated");
            updated.getColumnMetadataList().add(column("enabled", "NUMBER", 1, null).setComment("enabled flag"));
            OracleCompareTableInfo changes = strategy.compareTable(updated);
            assertTrue(changes.needModify(), "字段与注释变化应被识别");
            strategy.executeSql(updated, strategy.modifyTable(changes));

            OracleCompareTableInfo afterModify = strategy.compareTable(updated);
            assertFalse(afterModify.needModify(), afterModify.validateFailedMessage());
        } finally {
            if (created) {
                try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                    statement.execute("DROP TABLE \"" + tableName + "\" CASCADE CONSTRAINTS");
                } catch (SQLException ignore) {
                    // 清理失败不影响断言结果，避免掩盖原始异常
                }
            }
            DataSourceManager.cleanDataSource();
            IStrategy.clean();
        }
    }

    /**
     * 构造一张包含序列自增主键、注释与唯一索引的表。
     */
    private static DefaultTableMetadata metadata(String schema, String tableName, int codeLength, String comment) {
        DefaultTableMetadata table = new DefaultTableMetadata(null, tableName, schema, comment);
        ColumnMetadata id = column("id", "NUMBER", 19, 0).setPrimary(true).setAutoIncrement(true);
        ColumnMetadata code = column("case_code", "VARCHAR2", codeLength, null).setNotNull(true)
                .setComment("case code");
        ColumnMetadata amount = column("amount", "NUMBER", 18, 2);
        table.setColumnMetadataList(new ArrayList<>(Arrays.asList(id, code, amount)));

        IndexMetadata index = new IndexMetadata().setName("auto_idx_" + tableName + "_code")
                .setType(IndexTypeEnum.UNIQUE)
                .setColumns(Collections.singletonList(
                        IndexMetadata.IndexColumnParam.newInstance("case_code", IndexSortTypeEnum.ASC)));
        table.setIndexMetadataList(new ArrayList<>(Collections.singletonList(index)));
        return table;
    }

    /**
     * 构造列元数据。
     */
    private static ColumnMetadata column(String name, String type, Integer length, Integer scale) {
        return new ColumnMetadata().setName(name)
                .setType(new DatabaseTypeAndLength(type, length, scale, Collections.emptyList()));
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String valueOrDefault(String value, String defaultValue) {
        return hasText(value) ? value : defaultValue;
    }

    /**
     * 用配置的驱动建立连接的最小 DataSource 实现。
     */
    private static class DriverDataSource implements DataSource {

        private final String url;
        private final String user;
        private final String password;

        private DriverDataSource(String url, String user, String password) {
            this.url = url;
            this.user = user;
            this.password = password;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return DriverManager.getConnection(url, user, password);
        }

        @Override
        public Connection getConnection(String username, String pwd) throws SQLException {
            return DriverManager.getConnection(url, username, pwd);
        }

        @Override
        public PrintWriter getLogWriter() {
            return DriverManager.getLogWriter();
        }

        @Override
        public void setLogWriter(PrintWriter out) {
            DriverManager.setLogWriter(out);
        }

        @Override
        public void setLoginTimeout(int seconds) {
            DriverManager.setLoginTimeout(seconds);
        }

        @Override
        public int getLoginTimeout() {
            return DriverManager.getLoginTimeout();
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("Not a wrapper for " + iface.getName());
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }
    }
}
