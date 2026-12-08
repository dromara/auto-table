---
title: OceanBase
description: OceanBase（Oracle 模式）数据库适配说明
---

# OceanBase

AutoTable 提供 `auto-table-strategy-oceanbase`，用于维护 **OceanBase Oracle 模式**租户的表结构。

OceanBase 的租户分为 MySQL 模式与 Oracle 模式两种，两者在 SQL 语法、系统视图和类型体系上差异很大：

- Oracle 模式的系统视图（`USER_TAB_COLUMNS`、`USER_CONSTRAINTS`、`USER_INDEXES`、`USER_SEQUENCES` 等）、`COMMENT ON` 语法、序列与 PL/SQL 匿名块都与 Oracle 保持一致；
- MySQL 模式则与 MySQL 保持一致。

因此本策略只负责 Oracle 模式：内部复用 `auto-table-strategy-oracle` 的建表、结构比对与增量修改实现，仅覆盖方言名与版本判断两处差异。MySQL 模式租户请使用 MySQL 策略，详见[下文](#mysql-模式租户)。

## 为什么需要单独的策略

OceanBase Connector/J 从 **2.4.9** 起，`DatabaseMetaData.getDatabaseProductName()` 默认固定返回 `OceanBase`，不再随租户模式返回 `MySQL` 或 `Oracle`。AutoTable 依据该方法选择方言策略，因此在默认驱动配置下会出现：

```
没有找到对应的数据库（OceanBase）方言策略，无法自动维护表结构
```

引入本策略后即可自动命中，无需在实体上手工指定 `dialect`。

::: tip 与 useCompatibleMetadata 的关系
Connector/J 提供 `useCompatibleMetadata=true` 参数，开启后产品名会按租户模式返回 `MySQL`/`Oracle`，此时 AutoTable 会直接使用已有的 MySQL 或 Oracle 策略。两种方式都可以，使用本策略的好处是不必修改现有连接参数，也不会影响其它依赖产品名做判断的框架。
:::

## 依赖

```xml
<dependency>
    <groupId>org.dromara.autotable</groupId>
    <artifactId>auto-table-strategy-oceanbase</artifactId>
    <version>{{version}}</version>
</dependency>
```

本模块**不会**传递引入 OceanBase JDBC 驱动。请按实际部署环境引入 `com.oceanbase:oceanbase-client`（测试基线为 `2.4.14`），或直接使用应用已有的驱动，避免版本冲突。

## 测试基线

- OceanBase：V4.x，Oracle 模式租户
- JDBC 驱动：`com.oceanbase:oceanbase-client:2.4.14`
- Driver 类：`com.oceanbase.jdbc.Driver`
- JDBC URL 前缀：`jdbc:oceanbase://`

## 连接配置

```yaml
spring:
  datasource:
    url: jdbc:oceanbase://127.0.0.1:2881/ORCL
    driver-class-name: com.oceanbase.jdbc.Driver
    username: APP
    password: your-password
```

将主机、端口、租户/库名和账号替换为实际环境值。

## 方言选择

默认情况下 AutoTable 会通过 JDBC 连接自动识别 `OceanBase` 并选择本策略。如果需要显式固定方言：

```java
import org.dromara.autotable.annotation.AutoTable;
import org.dromara.autotable.core.constants.DatabaseDialect;

@AutoTable(dialect = DatabaseDialect.OceanBase)
public class User {
    // ...
}
```

## 类型映射

| Java 类型 | OceanBase（Oracle 模式）类型 |
|-----------|------------------------------|
| `String` / `char` / `Character` | `VARCHAR2(255)` |
| `Boolean` / `boolean` | `NUMBER(1,0)` |
| `Byte` / `byte` | `NUMBER(3,0)` |
| `Short` / `short` | `NUMBER(5,0)` |
| `Integer` / `int` | `NUMBER(10,0)` |
| `Long` / `long` / `BigInteger` | `NUMBER(19,0)` |
| `Float` / `float` | `BINARY_FLOAT` |
| `Double` / `double` | `BINARY_DOUBLE` |
| `BigDecimal` | `NUMBER(38,18)` |
| `java.util.Date` / `LocalDateTime` / `LocalTime` / `Timestamp` | `TIMESTAMP(6)` |
| `LocalDate` / `java.sql.Date` | `DATE` |

需要精确控制时，按 AutoTable 的通用方式使用 `@AutoColumn(type = "VARCHAR2", length = 64)` 或 `@ColumnType` 显式声明即可，类型名会原样下发给数据库。

## 主键自增

OceanBase Oracle 模式没有 MySQL 的 `AUTO_INCREMENT`，AutoTable 采用与 Oracle 策略一致的方式：

```sql
CREATE SEQUENCE "auto_seq_user";
CREATE TABLE "user" ("id" NUMBER(19) DEFAULT "auto_seq_user".NEXTVAL, ...);
```

OceanBase Oracle 模式支持 `CREATE SEQUENCE` 以及把 `seq.NEXTVAL` 作为列的默认值，因此策略**不会**像 Oracle 11g 那样在低版本下关闭主键自增，实体上的 `@PrimaryKey(autoIncrement = true)` 会被完整保留。

删除表时会一并清理同名的 `auto_seq_` 序列（在 PL/SQL 匿名块中通过 `EXECUTE IMMEDIATE` 完成）。

## 标识符与大小写

策略统一使用双引号包裹表名、字段名与索引名，实体中书写的小写名称会以大小写敏感的方式创建。读取现有结构时，除了精确匹配，还会对全大写的历史对象名做一次兜底匹配，因此从 Oracle 迁移过来的旧表（未加引号、实际存储为大写）也能被正确识别为同一张表。

## 结构比对来源

比对直接读取 Oracle 模式下的数据字典视图，不通过扫描实体推断现状：

- 列信息：`USER_TAB_COLUMNS` + `USER_COL_COMMENTS` + `USER_CONS_COLUMNS` / `USER_CONSTRAINTS`
- 索引信息：`USER_INDEXES`
- 表注释：`USER_TAB_COMMENTS`
- 序列信息：`USER_SEQUENCES`

这意味着连接账号需要对上述视图有读权限（Oracle 模式租户的普通用户默认即可读取自己 schema 下的 `USER_*` 视图）。

## MySQL 模式租户

OceanBase MySQL 模式的表结构与 MySQL 一致，请使用 MySQL 策略，二选一：

1. JDBC URL 增加 `useCompatibleMetadata=true`，驱动会返回 `MySQL`，AutoTable 自动选择 MySQL 策略；
2. 在实体上显式声明 `@AutoTable(dialect = DatabaseDialect.MySQL)`。

如果 MySQL 模式租户被本策略接管，生成的 DDL 会使用 Oracle 语法而执行失败，请务必确认租户模式。

## 集成测试

模块内的 `OceanBaseStrategyIntegrationTest` 只有在提供真实环境时才会执行，否则自动跳过：

```bash
export OCEANBASE_TEST_URL="jdbc:oceanbase://127.0.0.1:2881/ORCL"
export OCEANBASE_TEST_USER="APP"
export OCEANBASE_TEST_PASSWORD="your-password"
# 可选，默认取用户名大写
export OCEANBASE_TEST_SCHEMA="APP"

mvn -pl auto-table-strategy/auto-table-strategy-oceanbase test
```

测试会创建带随机后缀的独立表，验证建表、结构比对、增量加列与注释变更，并在结束时删除该表。

## 限制

- 本策略只维护表结构，不创建 OceanBase 集群、租户、用户或网络监听。
- 分区表、LOB 大字段的特殊存储参数、对象权限等厂商扩展能力未做额外适配，使用前请在目标版本验证。
- 复杂或版本相关的类型（如 `JSON`、`VECTOR`）建议通过 `@AutoColumn(type = "...")` 显式指定。
