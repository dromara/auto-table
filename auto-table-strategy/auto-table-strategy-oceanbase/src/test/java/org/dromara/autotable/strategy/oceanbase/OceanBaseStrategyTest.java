package org.dromara.autotable.strategy.oceanbase;

import org.dromara.autotable.annotation.AutoColumn;
import org.dromara.autotable.annotation.AutoTable;
import org.dromara.autotable.annotation.PrimaryKey;
import org.dromara.autotable.annotation.enums.IndexSortTypeEnum;
import org.dromara.autotable.annotation.enums.IndexTypeEnum;
import org.dromara.autotable.core.AutoTableGlobalConfig;
import org.dromara.autotable.core.constants.DatabaseDialect;
import org.dromara.autotable.core.converter.DatabaseTypeAndLength;
import org.dromara.autotable.core.strategy.ColumnMetadata;
import org.dromara.autotable.core.strategy.DefaultTableMetadata;
import org.dromara.autotable.core.strategy.IStrategy;
import org.dromara.autotable.core.strategy.IndexMetadata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OceanBase（Oracle 模式）策略的单元测试，不依赖真实数据库。
 *
 * @author auto-table
 */
class OceanBaseStrategyTest {

    private final OceanBaseStrategy strategy = new OceanBaseStrategy();

    /**
     * 每个用例独立注册策略，避免与其它模块的全局状态互相影响。
     */
    @BeforeEach
    void setUp() {
        IStrategy.setCurrentStrategy(strategy);
        AutoTableGlobalConfig.instance().addStrategy(strategy);
    }

    @AfterEach
    void tearDown() {
        IStrategy.clean();
        AutoTableGlobalConfig.clear();
    }

    /**
     * 方言名必须与 OceanBase Connector/J 的 getDatabaseProductName() 返回值一致，
     * 否则 AutoTableBootstrap 找不到策略。
     */
    @Test
    void matchesOceanBaseProductName() {
        assertEquals(DatabaseDialect.OceanBase, strategy.databaseDialect());
        assertEquals("OceanBase", strategy.databaseDialect());
    }

    /**
     * 策略需通过 SPI 暴露，AutoTableBootstrap#registerAllDbStrategy 依赖 ServiceLoader 加载。
     */
    @Test
    void isRegisteredThroughSpi() {
        boolean registered = false;
        for (IStrategy<?, ?> candidate : ServiceLoader.load(IStrategy.class)) {
            if (candidate instanceof OceanBaseStrategy) {
                registered = true;
            }
        }
        assertTrue(registered);
    }

    /**
     * Oracle 模式沿用 Oracle 的类型映射与双引号标识符。
     */
    @Test
    void reusesOracleTypeMappingAndQuoting() {
        assertEquals("VARCHAR2", strategy.typeMapping().get(String.class).getTypeName());
        assertEquals("NUMBER", strategy.typeMapping().get(Long.class).getTypeName());
        assertEquals("BINARY_DOUBLE", strategy.typeMapping().get(Double.class).getTypeName());
        assertEquals("\"case_code\"", strategy.wrapIdentifier("case_code"));
        // Oracle 模式不支持一次执行多条语句，因此不追加分号，原样返回
        assertEquals("SELECT 1 FROM DUAL", strategy.wrapSql("SELECT 1 FROM DUAL"));
    }

    /**
     * OceanBase Oracle 模式支持序列默认值，主键自增必须保留，
     * 同时该断言也证明这里不再触发 Oracle 的版本探测（否则无数据源时会直接抛异常）。
     */
    @Test
    void keepsAutoIncrementPrimaryKey() {
        DefaultTableMetadata table = strategy.analyseClass(CaseEntity.class);
        ColumnMetadata id = table.getColumnMetadataList().stream()
                .filter(column -> "id".equals(column.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未解析到主键字段 id"));
        assertTrue(id.isAutoIncrement());
        assertTrue(id.isPrimary());
        assertEquals("NUMBER", id.getType().getType());
        assertEquals("NUMBER(19,0)", id.getType().getDefaultFullType());
    }

    /**
     * 校验建表 SQL：序列 + 建表 + 主键 + 注释 + 索引，全部使用 Oracle 模式语法。
     */
    @Test
    void buildsOracleModeCreateSql() {
        DefaultTableMetadata table = tableMetadata();
        List<String> sql = strategy.createTable(table);
        String joined = String.join("\n", sql);

        assertTrue(sql.get(0).equals("CREATE SEQUENCE \"auto_seq_auto_table_ob_case\""), joined);
        assertTrue(sql.get(1).startsWith("CREATE TABLE \"auto_table_ob_case\" ("), joined);
        assertTrue(joined.contains("\"id\" NUMBER(19) DEFAULT \"auto_seq_auto_table_ob_case\".NEXTVAL"), joined);
        assertTrue(joined.contains("\"case_code\" VARCHAR2(64)"), joined);
        assertTrue(joined.contains("NOT NULL"), joined);
        assertTrue(joined.contains("\"amount\" NUMBER(18,2)"), joined);
        assertTrue(joined.contains("ALTER TABLE \"auto_table_ob_case\" ADD CONSTRAINT \"auto_pk_auto_table_ob_case\" PRIMARY KEY(\"id\")"), joined);
        assertTrue(joined.contains("COMMENT ON TABLE \"auto_table_ob_case\" IS 'case''s table'"), joined);
        assertTrue(joined.contains("COMMENT ON COLUMN \"auto_table_ob_case\".\"case_code\" IS 'case code'"), joined);
        assertTrue(joined.contains("CREATE UNIQUE INDEX \"auto_idx_ob_case_code\" ON \"auto_table_ob_case\"(\"case_code\" DESC)"), joined);
    }

    /**
     * 索引名长度上限沿用 Oracle 策略的保守取值，避免生成超长标识符。
     */
    @Test
    void keepsOracleIdentifierLimits() {
        assertEquals(30, strategy.indexNameMaxLength());
        assertFalse(strategy.identifier().isEmpty());
        assertEquals("\"", strategy.identifier());
    }

    /**
     * 生成一份典型的 Oracle 模式表元数据。
     */
    private static DefaultTableMetadata tableMetadata() {
        DefaultTableMetadata table = new DefaultTableMetadata(null, "auto_table_ob_case", "APP", "case's table");
        ColumnMetadata id = column("id", "NUMBER", 19, null).setPrimary(true).setAutoIncrement(true);
        ColumnMetadata code = column("case_code", "VARCHAR2", 64, null).setNotNull(true).setComment("case code");
        ColumnMetadata amount = column("amount", "NUMBER", 18, 2);
        table.setColumnMetadataList(new java.util.ArrayList<>(Arrays.asList(id, code, amount)));

        IndexMetadata index = new IndexMetadata().setName("auto_idx_ob_case_code")
                .setType(IndexTypeEnum.UNIQUE)
                .setColumns(Collections.singletonList(
                        IndexMetadata.IndexColumnParam.newInstance("case_code", IndexSortTypeEnum.DESC)));
        table.setIndexMetadataList(new java.util.ArrayList<>(Collections.singletonList(index)));
        return table;
    }

    private static ColumnMetadata column(String name, String type, Integer length, Integer scale) {
        return new ColumnMetadata().setName(name)
                .setType(new DatabaseTypeAndLength(type, length, scale, Collections.emptyList()));
    }

    /**
     * 用于验证注解解析的实体。
     */
    @AutoTable(value = "auto_table_ob_case", schema = "APP")
    static class CaseEntity {
        @PrimaryKey(autoIncrement = true)
        private Long id;
        @AutoColumn(length = 64, notNull = true)
        private String caseCode;
        @AutoColumn(length = 18, decimalLength = 2)
        private BigDecimal amount;
    }
}
