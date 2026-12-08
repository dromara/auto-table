package org.dromara.autotable.strategy.oceanbase;

import org.dromara.autotable.core.builder.ColumnMetadataBuilder;
import org.dromara.autotable.core.builder.DefaultTableMetadataBuilder;
import org.dromara.autotable.core.builder.IndexMetadataBuilder;
import org.dromara.autotable.core.constants.DatabaseDialect;
import org.dromara.autotable.core.strategy.DefaultTableMetadata;
import org.dromara.autotable.strategy.oracle.OracleStrategy;

/**
 * OceanBase（Oracle 模式）策略。
 *
 * <p>OceanBase Connector/J 从 2.4.9 起，{@link java.sql.DatabaseMetaData#getDatabaseProductName()} 默认固定返回
 * {@code OceanBase}（不再随租户模式返回 {@code MySQL} 或 {@code Oracle}），因此 Oracle 模式租户无法命中已有的
 * Oracle 策略，AutoTable 会提示“没有找到对应的数据库（OceanBase）方言策略”。本策略补齐该方言的注册。
 *
 * <p>OceanBase Oracle 模式在系统视图（{@code USER_TAB_COLUMNS}、{@code USER_CONSTRAINTS}、
 * {@code USER_IND_COLUMNS}、{@code USER_SEQUENCES} 等）、{@code COMMENT ON} 语法、序列与 PL/SQL 匿名块上
 * 与 Oracle 保持一致，因此这里直接复用 {@link OracleStrategy} 的建表、结构比对与增量修改逻辑，
 * 仅覆盖两处方言差异：
 *
 * <ul>
 *     <li>{@link #databaseDialect()} 返回 {@link DatabaseDialect#OceanBase}，与驱动返回的产品名对齐；</li>
 *     <li>{@link #analyseClass(Class)} 不再执行 Oracle 版本探测。Oracle 12c 以下不支持
 *     {@code DEFAULT seq.NEXTVAL}，需要关闭主键自增；而 OceanBase Oracle 模式支持
 *     {@code CREATE SEQUENCE} 与 {@code ALTER TABLE ... MODIFY col DEFAULT seq.NEXTVAL}，
 *     且 {@code v$version} 中也没有 Oracle 的 {@code Release x.y} 字样，沿用 Oracle 的版本判断会误判为低版本。</li>
 * </ul>
 *
 * <p><b>注意：</b>本策略面向 Oracle 模式租户。MySQL 模式租户的表结构与 MySQL 一致，请使用 MySQL 策略：
 * 在 JDBC URL 上追加 {@code useCompatibleMetadata=true} 让驱动返回 {@code MySQL}，或在实体上显式声明
 * {@code @AutoTable(dialect = DatabaseDialect.MySQL)}。
 */
public class OceanBaseStrategy extends OracleStrategy {

    private static final DefaultTableMetadataBuilder TABLE_METADATA_BUILDER = new DefaultTableMetadataBuilder(
            new ColumnMetadataBuilder(DatabaseDialect.OceanBase), new IndexMetadataBuilder());

    @Override
    public String databaseDialect() {
        return DatabaseDialect.OceanBase;
    }

    /**
     * 解析实体元数据。
     *
     * <p>与 Oracle 策略相比，这里不做版本探测：OceanBase Oracle 模式支持序列默认值，
     * 主键自增无需按 Oracle 版本降级处理。
     *
     * @param beanClass 实体类
     * @return 表元数据
     */
    @Override
    public DefaultTableMetadata analyseClass(Class<?> beanClass) {
        return TABLE_METADATA_BUILDER.build(beanClass);
    }
}
