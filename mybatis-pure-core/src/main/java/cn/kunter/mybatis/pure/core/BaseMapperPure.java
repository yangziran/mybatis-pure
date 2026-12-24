package cn.kunter.mybatis.pure.core;

import cn.kunter.mybatis.pure.exception.MyBatisPureException;
import cn.kunter.mybatis.pure.metadata.ColumnMetadata;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.metadata.MapperMetadataRegistry;
import cn.kunter.mybatis.pure.query.BatchQueryRequest;
import cn.kunter.mybatis.pure.query.PageRequest;
import cn.kunter.mybatis.pure.query.PageResult;
import cn.kunter.mybatis.pure.query.QuerySpec;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spi.SpiManager;
import org.apache.ibatis.annotations.DeleteProvider;
import org.apache.ibatis.annotations.InsertProvider;
import org.apache.ibatis.annotations.SelectProvider;
import org.apache.ibatis.annotations.UpdateProvider;
import org.mybatis.dynamic.sql.*;
import org.mybatis.dynamic.sql.delete.render.DeleteStatementProvider;
import org.mybatis.dynamic.sql.insert.InsertDSL;
import org.mybatis.dynamic.sql.insert.MultiRowInsertDSL;
import org.mybatis.dynamic.sql.insert.render.InsertStatementProvider;
import org.mybatis.dynamic.sql.insert.render.MultiRowInsertStatementProvider;
import org.mybatis.dynamic.sql.render.RenderingStrategies;
import org.mybatis.dynamic.sql.select.CountDSL;
import org.mybatis.dynamic.sql.select.QueryExpressionDSL;
import org.mybatis.dynamic.sql.select.SelectModel;
import org.mybatis.dynamic.sql.select.render.SelectStatementProvider;
import org.mybatis.dynamic.sql.update.UpdateDSL;
import org.mybatis.dynamic.sql.update.UpdateModel;
import org.mybatis.dynamic.sql.update.render.UpdateStatementProvider;
import org.mybatis.dynamic.sql.util.mybatis3.MyBatis3Utils;
import org.mybatis.dynamic.sql.where.WhereApplier;
import org.mybatis.dynamic.sql.where.WhereModel;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.regex.Pattern;

/**
 * 纯粹的 MyBatis Mapper 增强基座。 提供了防全表更新的防御性 API、自动织入逻辑删除/数据权限的全量条件钩子，以及选择性更新能力。
 * @param <T> 实体类型
 */
public interface BaseMapperPure<T> {

    /** 单次批量插入的最大记录数，防止 SQL 和驱动包无限膨胀。 */
    long MAX_INSERT_BATCH_SIZE = 2000;

    // ==========================================
    // 0. Provider 原语 (严禁暴露给上层业务直接调用)
    // ==========================================

    Pattern WHERE_PATTERN = Pattern.compile("\\bwhere\\b", Pattern.CASE_INSENSITIVE);

    /**
     * 判断 SQL 语句中是否包含独立的 WHERE 关键字（忽略大小写）
     */
    private static boolean containsWhereClause(String sql) {
        return sql != null && WHERE_PATTERN.matcher(sql).find();
    }

    /** 框架内部原语，业务代码禁止直接调用 */
    @InsertProvider(type = InternalSqlProviderAdapter.class, method = "insert")
    int __executeInsert(InsertStatementProvider<T> statement);

    /** 框架内部原语，业务代码禁止直接调用 */
    @InsertProvider(type = InternalSqlProviderAdapter.class, method = "insertMultiple")
    int __executeInsertMultiple(MultiRowInsertStatementProvider<T> statement);

    /** 框架内部原语，业务代码禁止直接调用 */
    @SelectProvider(type = InternalSqlProviderAdapter.class, method = "select")
    List<T> __executeSelectMany(SelectStatementProvider statement);

    /** 框架内部原语，业务代码禁止直接调用 */
    @SelectProvider(type = InternalSqlProviderAdapter.class, method = "select")
    Optional<T> __executeSelectOne(SelectStatementProvider statement);

    /**
     * 框架内部原语，业务代码禁止直接调用。
     * 常规更新在 Provider 执行前强制校验最终 SQL 必须包含 WHERE，
     * 防止绕过 {@link #update} 的调用方条件检查直接执行全表更新；
     * 显式全表更新请使用 {@link #updateAll}（内部走独立的 __executeUpdateAll 原语）。
     */
    default int __executeUpdate(UpdateStatementProvider statement) {
        if (!containsWhereClause(statement.getUpdateStatement())) {
            throw new IllegalStateException("【安全阻断】常规 update 原语要求最终 SQL 必须包含 where 条件。若确需全表更新，请显式调用 updateAll 方法！");
        }
        return __executeUpdateInternal(statement);
    }

    /** 框架内部原语的真实执行入口，业务代码禁止直接调用 */
    @UpdateProvider(type = InternalSqlProviderAdapter.class, method = "update")
    int __executeUpdateInternal(UpdateStatementProvider statement);

    /** 框架内部原语，业务代码禁止直接调用（显式全表更新专用，不做 WHERE 强制校验） */
    @UpdateProvider(type = InternalSqlProviderAdapter.class, method = "update")
    int __executeUpdateAll(UpdateStatementProvider statement);

    /**
     * 框架内部原语，业务代码禁止直接调用。
     * 常规删除在 Provider 执行前强制校验最终 SQL 必须包含 WHERE，
     * 防止绕过 {@link #delete} 的调用方条件检查直接执行全表删除；
     * 显式全表删除请使用 {@link #deleteAll}（内部走独立的 __executeDeleteAll 原语）。
     */
    default int __executeDelete(DeleteStatementProvider statement) {
        if (!containsWhereClause(statement.getDeleteStatement())) {
            throw new IllegalStateException("【安全阻断】常规 delete 原语要求最终 SQL 必须包含 where 条件。若确需全表删除，请显式调用 deleteAll 方法！");
        }
        return __executeDeleteInternal(statement);
    }

    /** 框架内部原语的真实执行入口，业务代码禁止直接调用 */
    @DeleteProvider(type = InternalSqlProviderAdapter.class, method = "delete")
    int __executeDeleteInternal(DeleteStatementProvider statement);

    /** 框架内部原语，业务代码禁止直接调用（显式全表删除专用，不做 WHERE 强制校验） */
    @DeleteProvider(type = InternalSqlProviderAdapter.class, method = "delete")
    int __executeDeleteAll(DeleteStatementProvider statement);

    private int doExecuteInsert(InsertStatementProvider<T> statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeInsert(statement));
    }

    private int doExecuteInsertMultiple(MultiRowInsertStatementProvider<T> statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeInsertMultiple(statement));
    }

    private List<T> doExecuteSelectMany(SelectStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeSelectMany(statement));
    }

    private Optional<T> doExecuteSelectOne(SelectStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeSelectOne(statement));
    }

    private long doExecuteCount(SelectStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeCount(statement));
    }

    private List<Map<String, Object>> doExecuteSelectProjection(SelectStatementProvider statement) {
        List<Map<String, Object>> rows = InternalSqlProviderAdapter.executeInternal(() -> __executeSelectProjection(statement));
        List<Map<String, Object>> normalized = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Map<String, Object> lowerKeyRow = new LinkedHashMap<>();
            row.forEach((key, value) -> lowerKeyRow.put(key == null ? null : key.toLowerCase(Locale.ROOT), value));
            normalized.add(lowerKeyRow);
        }
        return normalized;
    }

    private int doExecuteUpdate(UpdateStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeUpdate(statement));
    }

    private int doExecuteUpdateAll(UpdateStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeUpdateAll(statement));
    }

    private int doExecuteDelete(DeleteStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeDelete(statement));
    }

    private int doExecuteDeleteAll(DeleteStatementProvider statement) {
        return InternalSqlProviderAdapter.executeInternal(() -> __executeDeleteAll(statement));
    }

    // ==========================================
    // 1. Metadata 辅助方法
    // ==========================================

    /** 框架内部原语，业务代码禁止直接调用 */
    @SelectProvider(type = InternalSqlProviderAdapter.class, method = "select")
    long __executeCount(SelectStatementProvider statement);

    /** 框架内部原语，业务代码禁止直接调用 */
    @SelectProvider(type = InternalSqlProviderAdapter.class, method = "select")
    List<Map<String, Object>> __executeSelectProjection(SelectStatementProvider statement);

    /**
     * 获取当前 Mapper 绑定的实体元数据
     * @return 实体元数据
     */
    default EntityMetadata metadata() {
        return MapperMetadataRegistry.get(this);
    }

    /**
     * 获取当前 Mapper 绑定的动态 SQL 表定义
     * @return 动态 SQL 表定义
     */
    default AliasableSqlTable<?> table() {
        return metadata().table();
    }

    // ==========================================
    // 1. 核心钩子：全量条件自动织入 (逻辑删除 / 数据权限等)
    // ==========================================

    /**
     * 获取当前 Mapper 绑定的所有查询列
     * @return 查询列数组
     */
    default BasicColumn[] columns() {
        return metadata().selectColumns();
    }

    // ==========================================
    // 2. 查询操作 (Select / Count)
    // ==========================================

    /**
     * 获取全局过滤条件（如逻辑删除、多租户等）
     * @return 过滤条件列表
     */
    @SuppressWarnings("unchecked")
    default List<AndOrCriteriaGroup> getGlobalFilters() {
        List<AndOrCriteriaGroup> criteria = new ArrayList<>();

        // 逻辑删除织入
        metadata().logicDeleteColumn().ifPresent(col -> {
            Object logicUnDeletedValue = col.logicUnDeletedValue();
            if (logicUnDeletedValue != null) {
                criteria.add(SqlBuilder.and((SqlColumn<Object>) col.column(),
                        SqlBuilder.isEqualTo(logicUnDeletedValue)));
            }
        });

        SpiManager.getDataFilterHandlers().forEach(h -> {
            List<AndOrCriteriaGroup> filters = h.getGlobalFilters(metadata());
            if (filters != null) criteria.addAll(filters);
        });
        return criteria;
    }

    /**
     * 根据条件查询多条记录
     * @param whereApplier WHERE 条件构造器
     * @return 实体列表
     */
    default List<T> select(Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier) {
        var builder = SqlBuilder.select(columns()).from(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        applySelectConditions(builder, whereApplier);
        return doExecuteSelectMany(builder.build().render(RenderingStrategies.MYBATIS3));
    }

    /**
     * 根据条件查询多条记录（支持排序，不分页）
     * @param whereApplier WHERE 条件构造器
     * @param sortColumn 排序字段（为 null 则不排序）
     * @param descending 是否降序
     * @return 实体列表
     */
    default List<T> select(Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier,
                           SqlColumn<?> sortColumn, boolean descending) {
        var builder = SqlBuilder.select(columns()).from(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        applySelectConditions(builder, whereApplier);

        var queryDsl = sortColumn != null ? builder.orderBy(descending ? sortColumn.descending() : sortColumn) :
                builder;
        return doExecuteSelectMany(queryDsl.build().render(RenderingStrategies.MYBATIS3));
    }

    /**
     * 根据条件分页查询多条记录（支持排序与分页）
     * @param whereApplier WHERE 条件构造器
     * @param sortColumn 排序字段，页面分页必须指定
     * @param descending 是否降序
     * @param offset 分页偏移量，不得为负数
     * @param limit 每页数量，不得超过页面默认上限
     * @return 实体列表
     */
    default List<T> selectPage(Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier,
                               SqlColumn<?> sortColumn, boolean descending, long offset, long limit) {
        if (sortColumn == null) {
            throw new IllegalArgumentException("页面分页必须指定排序字段");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("分页偏移量不得为负数");
        }
        if (limit < 1 || limit > PageRequest.DEFAULT_MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页条数必须为正数且不能超过页面默认上限");
        }
        var builder = SqlBuilder.select(columns()).from(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        applySelectConditions(builder, whereApplier);

        var queryDsl = builder.orderBy(descending ? sortColumn.descending() : sortColumn);
        return doExecuteSelectMany(queryDsl.limit(limit).offset(offset).build().render(RenderingStrategies.MYBATIS3));
    }

    /** 页面分页：稳定排序、可选 COUNT、偏移量安全计算；严格一致性由调用方只读事务保证。 */
    default PageResult<T> selectPage(QuerySpec querySpec, PageRequest request) {
        Objects.requireNonNull(querySpec, "查询条件不能为空");
        Objects.requireNonNull(request, "分页请求不能为空");
        if (!querySpec.hasOrder()) {
            throw new IllegalArgumentException("页面分页必须指定稳定排序，并建议追加唯一主键作为兜底");
        }
        Long total = request.countTotal() ? count(querySpec) : null;
        long offset = request.offset();
        if (total != null && offset >= total) {
            return new PageResult<>(List.of(), total, request.pageNo(), request.pageSize(), false);
        }
        long fetchSize = request.countTotal() ? request.pageSize() : Math.addExact(request.pageSize(), 1);
        List<T> records = new ArrayList<>(select(querySpec, offset, fetchSize));
        boolean hasNext;
        if (total != null) {
            hasNext = offset + records.size() < total;
        } else {
            hasNext = records.size() > request.pageSize();
            if (hasNext) {
                records.remove(records.size() - 1);
            }
        }
        return new PageResult<>(records, total, request.pageNo(), request.pageSize(), hasNext);
    }

    /** 按数值主键游标读取一批数据，不执行 COUNT；afterId 为首轮传 null。 */
    default List<T> selectBatch(QuerySpec querySpec, BatchQueryRequest request, Long afterId) {
        Objects.requireNonNull(querySpec, "查询条件不能为空");
        Objects.requireNonNull(request, "批读请求不能为空");
        ColumnMetadata idMeta = metadata().idColumn()
                .orElseThrow(() -> new IllegalArgumentException("游标批读要求实体存在数值主键"));
        // 主键类型预校验必须在首次查询和业务回调之前完成，避免批处理执行一半才失败
        Class<?> idType = idMeta.javaType();
        if (idType != Long.class && idType != long.class && idType != Integer.class && idType != int.class) {
            throw new MyBatisPureException("游标批读仅支持 Long/Integer 类型主键，当前类型: " + idType.getName());
        }
        SqlColumn<Object> idColumn = (SqlColumn<Object>) idMeta.column();
        QuerySpec batchSpec = querySpec.clearOrder();
        if (afterId != null) {
            batchSpec = batchSpec.and(idColumn, SqlBuilder.isGreaterThan(afterId));
        }
        batchSpec = batchSpec.orderBy(idColumn);
        return select(batchSpec, 0, request.batchSize());
    }

    /** 游标分批处理，避免导出时把全表或大 OFFSET 结果一次性载入内存。 */
    default long processBatches(QuerySpec querySpec, BatchQueryRequest request, Consumer<List<T>> consumer) {
        Objects.requireNonNull(consumer, "批处理器不能为空");
        long processed = 0;
        Long afterId = null;
        while (processed < request.maxRows()) {
            long fetchSize = Math.min(request.batchSize(), request.maxRows() - processed);
            List<T> batch = selectBatch(querySpec, request.withBatchSize(fetchSize), afterId);
            if (batch.isEmpty()) {
                break;
            }
            Object lastId;
            try {
                lastId = metadata().idColumn().orElseThrow().field().get(batch.get(batch.size() - 1));
            } catch (IllegalAccessException e) {
                throw new MyBatisPureException("无法读取游标批读主键", e);
            }
            if (!(lastId instanceof Number number)) {
                throw new MyBatisPureException("游标批读仅支持数值主键");
            }
            afterId = number.longValue();
            consumer.accept(List.copyOf(batch));
            processed += batch.size();
            if (batch.size() < fetchSize) {
                break;
            }
        }
        return processed;
    }

    /**
     * 根据条件查询单条记录
     * @param whereApplier WHERE 条件构造器
     * @return 实体对象（Optional 包装）
     */
    default Optional<T> selectOne(Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier) {
        var builder = SqlBuilder.select(columns()).from(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        applySelectConditions(builder, whereApplier);
        return doExecuteSelectOne(builder.build().render(RenderingStrategies.MYBATIS3));
    }

    /**
     * 根据主键查询单条记录
     * @param id 主键值
     * @return 实体对象（Optional 包装）
     */
    @SuppressWarnings("unchecked")
    default Optional<T> selectById(Object id) {
        SqlColumn<Object> idCol = (SqlColumn<Object>) metadata().idColumn()
                .orElseThrow(() -> new IllegalArgumentException("No @TableId found for " + metadata().entityType()
                        .getName())).column();
        return selectOne(c -> c.and(idCol, SqlBuilder.isEqualTo(id)));
    }

    /** 按主键执行悲观锁查询，必须在事务中调用；UPDATE 不使用 FOR UPDATE 后缀。 */
    default Optional<T> selectByIdForUpdate(Object id) {
        Objects.requireNonNull(id, "主键不能为空");
        SqlColumn<Object> idCol = (SqlColumn<Object>) metadata().idColumn()
                .orElseThrow(() -> new IllegalArgumentException("No @TableId found for " + metadata().entityType()
                        .getName())).column();
        var builder = SqlBuilder.select(columns()).from(table());
        var whereBuilder = builder.where();
        List<AndOrCriteriaGroup> filters = getGlobalFilters();
        if (!filters.isEmpty()) {
            whereBuilder.and(SqlBuilder.group(filters));
        }
        whereBuilder.and(idCol, SqlBuilder.isEqualTo(id));
        return doExecuteSelectOne(whereBuilder.forUpdate().build().render(RenderingStrategies.MYBATIS3));
    }

    // ==========================================
    // 3. 插入操作 (Insert) - 集成审计
    // ==========================================

    /**
     * 按指定投影列与条件执行只读投影/聚合查询，自动织入全局过滤条件。
     * 仅用于 Mapper 层数据库端 SUM/COUNT 等聚合或专用只读投影，返回列别名到值的映射；
     * 为屏蔽 H2/MySQL 别名大小写方言差异，返回 Map 的 key 统一归一化为小写（建议投影别名直接使用小写）；
     * 无匹配行时若含 COUNT 则返回含计数值的单行（SUM 键可能缺省或为 null），纯 SUM 等全 NULL 行不放入返回列表（返回空列表）。
     * @param projectionColumns 投影列（通过 Dynamic SQL 强类型列与聚合函数组装，并显式指定别名）
     * @param whereApplier WHERE 条件构造器
     * @return 投影结果列表
     */
    default List<Map<String, Object>> selectProjection(BasicColumn[] projectionColumns,
            Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier) {
        Objects.requireNonNull(projectionColumns, "投影列不能为空");
        if (projectionColumns.length == 0) {
            throw new IllegalArgumentException("投影列不能为空数组");
        }
        var builder = SqlBuilder.select(projectionColumns).from(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        applySelectConditions(builder, whereApplier);
        return doExecuteSelectProjection(builder.build().render(RenderingStrategies.MYBATIS3));
    }

    /**
     * 根据条件统计记录数
     * @param whereApplier WHERE 条件构造器
     * @return 记录数
     */
    default long count(Consumer<CountDSL<SelectModel>.CountWhereBuilder> whereApplier) {
        var builder = SqlBuilder.countFrom(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        var userBuilder = SqlBuilder.countFrom(table());
        userBuilder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        if (whereApplier != null) {
            whereApplier.accept(userBuilder.where());
        }
        var whereBuilder = builder.where();
        List<AndOrCriteriaGroup> criteria = mergedCriteria(userBuilder.build().queryExpressions().findFirst().orElseThrow().whereModel().orElse(null), getGlobalFilters());
        if (!criteria.isEmpty()) {
            whereBuilder.and(criteria);
        }
        return doExecuteCount(builder.build().render(RenderingStrategies.MYBATIS3));
    }

    /**
     * 插入单条记录，自动触发审计填充
     * 审计填充对实体的临时修改（如字段加密）会在写入完成后通过 afterWrite 配对恢复
     * @param entity 实体对象
     * @return 影响行数
     */
    default int insert(T entity) {
        List<AuditFillHandler> handlers = SpiManager.getAuditFillHandlers();
        return executeWithAudit(entity, handlers, true, () -> MyBatis3Utils.insert(this::doExecuteInsert, entity, table(),
                (InsertDSL<T> c) -> {
                    for (ColumnMetadata colMeta : metadata().columns()) {
                        try {
                            Object value = colMeta.field().get(entity);
                            if (value != null) {
                                c.map((SqlColumn<Object>) colMeta.column()).toProperty(colMeta.field().getName());
                            }
                        } catch (Exception e) {
                            throw new MyBatisPureException("无法读取实体字段值: " + colMeta.property(), e);
                        }
                    }
                    return c;
                }));
    }

    /** 选择性批量插入：按非空列分组，保留数据库 DEFAULT，并限制单批大小。 */
    default int insertBatchSelective(Collection<? extends T> entities) {
        return insertBatchSelective(entities, 500);
    }

    default int insertBatchSelective(Collection<? extends T> entities, int batchSize) {
        if (entities == null || entities.isEmpty()) {
            return 0;
        }
        if (batchSize < 1 || batchSize > MAX_INSERT_BATCH_SIZE) {
            throw new IllegalArgumentException("批量插入大小必须在1到2000之间");
        }
        List<AuditFillHandler> handlers = SpiManager.getAuditFillHandlers();
        Map<T, List<AuditFillHandler>> filledEntities = new IdentityHashMap<>();
        Throwable failure = null;
        try {
            Map<List<String>, List<T>> groups = new LinkedHashMap<>();
            Map<List<String>, List<ColumnMetadata>> groupColumns = new HashMap<>();
            for (T entity : entities) {
                if (entity == null) {
                    throw new MyBatisPureException("批量插入不允许包含null实体");
                }
                T current = entity;
                fillHandlers(current, handlers, true, filledEntities);
                List<ColumnMetadata> nonNullColumns = new ArrayList<>();
                for (ColumnMetadata colMeta : metadata().columns()) {
                    try {
                        if (colMeta.field().get(current) != null) {
                            nonNullColumns.add(colMeta);
                        }
                    } catch (IllegalAccessException e) {
                        throw new MyBatisPureException("无法读取实体字段值: " + colMeta.property(), e);
                    }
                }
                if (nonNullColumns.isEmpty()) {
                    throw new MyBatisPureException("批量插入实体至少需要一个非空字段");
                }
                List<String> key = nonNullColumns.stream().map(ColumnMetadata::property).toList();
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(current);
                groupColumns.putIfAbsent(key, nonNullColumns);
            }
            int affected = 0;
            for (Map.Entry<List<String>, List<T>> group : groups.entrySet()) {
                List<T> values = group.getValue();
                List<ColumnMetadata> columns = groupColumns.get(group.getKey());
                for (int start = 0; start < values.size(); start += batchSize) {
                    int end = Math.min(values.size(), start + batchSize);
                    affected += insertBatchColumns(new ArrayList<>(values.subList(start, end)), columns);
                }
            }
            return affected;
        } catch (RuntimeException | Error e) {
            failure = e;
            throw e;
        } finally {
            afterWriteHandlers(filledEntities, failure);
        }
    }

    // ==========================================
    // 4. 更新操作 (Update) - 强安全网守护
    // ==========================================

    /**
     * 批量插入多条记录，自动触发审计填充
     * 单条 SQL 最多映射 {@link #MAX_INSERT_BATCH_SIZE} 条记录，超出时自动分批执行；
     * 分批之间不在框架内部开启事务，需要原子性时由调用方事务保证；
     * 审计填充对实体的临时修改会在写入完成后通过 afterWrite 配对恢复
     * @param entities 实体对象集合
     * @return 影响行数
     */
    default int insertBatch(Collection<? extends T> entities) {
        if (entities == null || entities.isEmpty()) return 0;
        List<AuditFillHandler> handlers = SpiManager.getAuditFillHandlers();
        List<T> allEntities = new ArrayList<>(entities);
        Map<T, List<AuditFillHandler>> filledEntities = new IdentityHashMap<>();
        Throwable failure = null;
        try {
            for (T entity : allEntities) {
                if (entity == null) {
                    throw new MyBatisPureException("批量插入不允许包含null实体");
                }
                fillHandlers(entity, handlers, true, filledEntities);
            }
            int batchLimit = (int) MAX_INSERT_BATCH_SIZE;
            int affected = 0;
            for (int start = 0; start < allEntities.size(); start += batchLimit) {
                List<T> chunk = allEntities.subList(start, Math.min(allEntities.size(), start + batchLimit));
                affected += MyBatis3Utils.insertMultiple(this::doExecuteInsertMultiple, chunk, table(),
                        (MultiRowInsertDSL<T> c) -> {
                            for (ColumnMetadata colMeta : metadata().columns()) {
                                c.map((SqlColumn<Object>) colMeta.column()).toProperty(colMeta.field().getName());
                            }
                            return c;
                        });
            }
            return affected;
        } catch (RuntimeException | Error e) {
            failure = e;
            throw e;
        } finally {
            afterWriteHandlers(filledEntities, failure);
        }
    }

    /**
     * 根据主键选择性更新记录（为空的字段不更新），自动触发审计填充
     * @param entity 实体对象
     * @return 影响行数
     */
    @SuppressWarnings("unchecked")
    default int updateById(T entity) {
        rejectVersionBypass("updateById");
        List<AuditFillHandler> handlers = SpiManager.getAuditFillHandlers();
        return executeWithAudit(entity, handlers, false, () -> {
            SqlColumn<Object> idCol = (SqlColumn<Object>) metadata().idColumn()
                    .orElseThrow(() -> new IllegalArgumentException("No @TableId found for " + metadata().entityType()
                            .getName())).column();

            Object idValue = null;
            try {
                idValue = metadata().idColumn().get().field().get(entity);
            } catch (IllegalAccessException e) {
                throw new MyBatisPureException("无法读取实体主键值", e);
            }

            if (idValue == null) {
                throw new IllegalArgumentException("ID value cannot be null for updateById");
            }

            var builder = SqlBuilder.update(table());

            // 自动构建 SET (Selective Update)
            for (ColumnMetadata colMeta : metadata().columns()) {
                if (colMeta.isId()) continue;
                try {
                    Object val = colMeta.field().get(entity);
                    if (val != null) {
                        builder.set((SqlColumn<Object>) colMeta.column()).equalTo(val);
                    }
                } catch (IllegalAccessException e) {
                    throw new MyBatisPureException("无法读取实体字段值: " + colMeta.property(), e);
                }
            }

            var whereBuilder = builder.where(idCol, SqlBuilder.isEqualTo(idValue));

            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (filters != null && !filters.isEmpty()) {
                whereBuilder.and(SqlBuilder.group(filters));
            }

            UpdateStatementProvider provider = builder.build().render(RenderingStrategies.MYBATIS3);
            return doExecuteUpdate(provider);
        });
    }

    /** 选择性乐观锁更新：WHERE 同时限定主键和旧版本，成功时写入下一版本。 */
    default int updateByIdWithVersion(T entity) {
        return updateByIdWithVersion(entity, true);
    }

    /** 全字段乐观锁更新：非主键字段包含 null，用于需要显式清空列的场景。 */
    default int updateByIdAllWithVersion(T entity) {
        return updateByIdWithVersion(entity, false);
    }

    private int updateByIdWithVersion(T entity, boolean selective) {
        Objects.requireNonNull(entity, "更新实体不能为空");
        List<AuditFillHandler> handlers = SpiManager.getAuditFillHandlers();
        return executeWithAudit(entity, handlers, false, () -> doUpdateByIdWithVersion(entity, selective));
    }

    private int doUpdateByIdWithVersion(T entity, boolean selective) {
        ColumnMetadata idMeta = metadata().idColumn()
                .orElseThrow(() -> new IllegalArgumentException("乐观锁更新要求存在@TableId"));
        ColumnMetadata versionMeta = metadata().versionColumn()
                .orElseThrow(() -> new IllegalArgumentException("乐观锁更新要求存在Pure @Version"));
        try {
            Object idValue = idMeta.field().get(entity);
            Object versionValue = versionMeta.field().get(entity);
            if (idValue == null || !(versionValue instanceof Number expectedVersion)) {
                throw new IllegalArgumentException("主键和版本号不能为空，版本号必须是数值");
            }
            Object nextVersion;
            if (expectedVersion instanceof Integer) {
                nextVersion = Math.addExact(expectedVersion.intValue(), 1);
            } else if (expectedVersion instanceof Long) {
                nextVersion = Math.addExact(expectedVersion.longValue(), 1);
            } else {
                throw new IllegalArgumentException("乐观锁版本仅支持Integer或Long");
            }
            var builder = SqlBuilder.update(table());
            for (ColumnMetadata colMeta : metadata().columns()) {
                if (colMeta.isId() || colMeta.isVersion()) {
                    continue;
                }
                Object value = colMeta.field().get(entity);
                if (value != null) {
                    builder.set((SqlColumn<Object>) colMeta.column()).equalTo(value);
                } else if (!selective) {
                    builder.set((SqlColumn<Object>) colMeta.column()).equalToOrNull(value);
                }
            }
            builder.set((SqlColumn<Object>) versionMeta.column()).equalTo(nextVersion);
            var whereBuilder = builder.where((SqlColumn<Object>) idMeta.column(), SqlBuilder.isEqualTo(idValue))
                    .and((SqlColumn<Object>) versionMeta.column(), SqlBuilder.isEqualTo(expectedVersion));
            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (!filters.isEmpty()) {
                whereBuilder.and(SqlBuilder.group(filters));
            }
            return doExecuteUpdate(builder.build().render(RenderingStrategies.MYBATIS3));
        } catch (IllegalAccessException e) {
            throw new MyBatisPureException("无法读取乐观锁更新字段", e);
        }
    }

    /**
     * 根据主键全字段更新记录（包含 null 字段，用于显式置空场景），自动触发审计填充
     * @param entity 实体对象
     * @return 影响行数
     */
    @SuppressWarnings("unchecked")
    default int updateByIdAll(T entity) {
        rejectVersionBypass("updateByIdAll");
        List<AuditFillHandler> handlers = SpiManager.getAuditFillHandlers();
        return executeWithAudit(entity, handlers, false, () -> {
            SqlColumn<Object> idCol = (SqlColumn<Object>) metadata().idColumn()
                    .orElseThrow(() -> new IllegalArgumentException("No @TableId found for " + metadata().entityType()
                            .getName())).column();

            Object idValue = null;
            try {
                idValue = metadata().idColumn().get().field().get(entity);
            } catch (IllegalAccessException e) {
                throw new MyBatisPureException("无法读取实体主键值", e);
            }

            if (idValue == null) {
                throw new IllegalArgumentException("ID value cannot be null for updateByIdAll");
            }

            var builder = SqlBuilder.update(table());

            // 全字段更新 (含 null 字段, null 值生成 = null 置空)
            for (ColumnMetadata colMeta : metadata().columns()) {
                if (colMeta.isId()) continue;
                try {
                    Object val = colMeta.field().get(entity);
                    builder.set((SqlColumn<Object>) colMeta.column()).equalToOrNull(val);
                } catch (IllegalAccessException e) {
                    throw new MyBatisPureException("无法读取实体字段值: " + colMeta.property(), e);
                }
            }

            var whereBuilder = builder.where(idCol, SqlBuilder.isEqualTo(idValue));

            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (filters != null && !filters.isEmpty()) {
                whereBuilder.and(SqlBuilder.group(filters));
            }

            UpdateStatementProvider provider = builder.build().render(RenderingStrategies.MYBATIS3);
            return doExecuteUpdate(provider);
        });
    }

    /**
     * 根据条件更新记录，防全表更新
     * @param applier 更新条件构造器
     * @return 影响行数
     * @throws IllegalStateException 如果没有 WHERE 条件
     */
    default int update(Consumer<UpdateDSL<UpdateModel>> applier) {
        var builder = SqlBuilder.update(table());
        if (applier != null) applier.accept(builder);

        UpdateModel userModel = builder.build();
        UpdateStatementProvider userStatement = userModel.render(RenderingStrategies.MYBATIS3);
        if (!containsWhereClause(userStatement.getUpdateStatement())) {
            throw new IllegalStateException("【安全阻断】常规 update 操作必须包含调用方 where 条件。若确需全表更新，请显式调用 updateAll 方法！");
        }
        return doExecuteUpdate(renderUpdateWithFilters(userModel));
    }

    // ==========================================
    // 5. 删除操作 (Delete) - 强安全网守护
    // ==========================================

    /**
     * 全表更新记录
     * @param applier 更新条件构造器
     * @return 影响行数
     */
    default int updateAll(Consumer<UpdateDSL<UpdateModel>> applier) {
        var builder = SqlBuilder.update(table());
        if (applier != null) applier.accept(builder);

        return doExecuteUpdateAll(renderUpdateWithFilters(builder.build()));
    }

    /**
     * 根据主键删除记录，支持逻辑删除
     * @param id 主键值
     * @return 影响行数
     */
    @SuppressWarnings("unchecked")
    default int deleteById(Object id) {
        SqlColumn<Object> idCol = (SqlColumn<Object>) metadata().idColumn()
                .orElseThrow(() -> new IllegalArgumentException("No @TableId found for " + metadata().entityType()
                        .getName())).column();

        if (metadata().logicDeleteColumn().isPresent()) {
            var colMeta = metadata().logicDeleteColumn().get();
            var builder = SqlBuilder.update(table());
            builder.set((SqlColumn<Object>) colMeta.column()).equalTo(colMeta.logicDeletedValue());
            var whereBuilder = builder.where(idCol, SqlBuilder.isEqualTo(id));

            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (filters != null && !filters.isEmpty()) {
                whereBuilder.and(SqlBuilder.group(filters));
            }
            return doExecuteUpdate(builder.build().render(RenderingStrategies.MYBATIS3));
        } else {
            var builder = SqlBuilder.deleteFrom(table());
            var whereBuilder = builder.where(idCol, SqlBuilder.isEqualTo(id));
            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (filters != null && !filters.isEmpty()) {
                whereBuilder.and(SqlBuilder.group(filters));
            }
            return doExecuteDelete(builder.build().render(RenderingStrategies.MYBATIS3));
        }
    }

    /**
     * 根据条件删除记录，防全表删除，支持逻辑删除
     * @param whereApplier WHERE 条件构造器
     * @return 影响行数
     * @throws IllegalStateException 如果没有 WHERE 条件
     */
    default int delete(WhereApplier whereApplier) {
        if (whereApplier == null || (whereApplier.initialCriterion() instanceof NullCriterion
                && whereApplier.subCriteria().isEmpty())) {
            throw new IllegalStateException("【安全阻断】常规 delete 操作必须包含调用方 where 条件。若确需全表删除，请显式调用 deleteAll 方法！");
        }
        var userDelete = SqlBuilder.deleteFrom(table());
        userDelete.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        userDelete.applyWhere(whereApplier);
        DeleteStatementProvider userStatement = userDelete.build().render(RenderingStrategies.MYBATIS3);
        if (!containsWhereClause(userStatement.getDeleteStatement())) {
            throw new IllegalStateException("【安全阻断】常规 delete 操作必须包含实际渲染的调用方 where 条件。若确需全表删除，请显式调用 deleteAll 方法！");
        }
        CriteriaGroup userCriterion = groupedCriterion(whereApplier.initialCriterion(), whereApplier.subCriteria());
        List<AndOrCriteriaGroup> filters = getGlobalFilters();
        if (metadata().logicDeleteColumn().isPresent()) {
            var colMeta = metadata().logicDeleteColumn().get();
            var builder = SqlBuilder.update(table());
            builder.set((SqlColumn<Object>) colMeta.column()).equalTo(colMeta.logicDeletedValue());
            var whereBuilder = builder.where(userCriterion);
            if (!filters.isEmpty()) {
                whereBuilder.and(SqlBuilder.group(filters));
            }
            return doExecuteUpdate(builder.build().render(RenderingStrategies.MYBATIS3));
        }
        var builder = SqlBuilder.deleteFrom(table());
        var whereBuilder = builder.where(userCriterion);
        if (!filters.isEmpty()) {
            whereBuilder.and(SqlBuilder.group(filters));
        }
        return doExecuteDelete(builder.build().render(RenderingStrategies.MYBATIS3));
    }

    private void applySelectConditions(QueryExpressionDSL<SelectModel> builder,
            Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier) {
        var userBuilder = SqlBuilder.select(columns()).from(table());
        userBuilder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        if (whereApplier != null) {
            whereApplier.accept(userBuilder.where());
        }
        List<AndOrCriteriaGroup> criteria = mergedCriteria(userBuilder.build().queryExpressions().findFirst().orElseThrow().whereModel().orElse(null), getGlobalFilters());
        if (!criteria.isEmpty()) {
            builder.where().and(criteria);
        }
    }

    private List<AndOrCriteriaGroup> mergedCriteria(WhereModel userWhere, List<AndOrCriteriaGroup> filters) {
        List<AndOrCriteriaGroup> values = new ArrayList<>();
        if (userWhere != null) {
            SqlCriterion userCriterion = groupedCriterion(userWhere.initialCriterion(), userWhere.subCriteria());
            if (userCriterion != null) {
                values.add(SqlBuilder.and(userCriterion));
            }
        }
        if (filters != null && !filters.isEmpty()) {
            values.add(SqlBuilder.and(SqlBuilder.group(filters)));
        }
        return values;
    }

    private CriteriaGroup groupedCriterion(SqlCriterion initialCriterion, List<AndOrCriteriaGroup> subCriteria) {
        List<AndOrCriteriaGroup> values = new ArrayList<>();
        if (initialCriterion != null && !(initialCriterion instanceof NullCriterion)) {
            values.add(SqlBuilder.and(initialCriterion));
        }
        values.addAll(subCriteria);
        return values.isEmpty() ? null : SqlBuilder.group(values);
    }

    private UpdateStatementProvider renderUpdateWithFilters(UpdateModel userModel) {
        List<AndOrCriteriaGroup> criteria = mergedCriteria(userModel.whereModel().orElse(null), getGlobalFilters());
        UpdateModel.Builder builder = UpdateModel.withTable(userModel.table())
                .withColumnMappings(userModel.columnMappings().toList())
                .withLimit(userModel.limit().orElse(null))
                .withOrderByModel(userModel.orderByModel().orElse(null))
                .withStatementConfiguration(userModel.statementConfiguration());
        userModel.tableAlias().ifPresent(builder::withTableAlias);
        if (!criteria.isEmpty()) {
            WhereModel whereModel = new WhereModel.Builder()
                    .withInitialCriterion(criteria.get(0).initialCriterion())
                    .withSubCriteria(criteria.subList(1, criteria.size()))
                    .build();
            builder.withWhereModel(whereModel);
        }
        return builder.build().render(RenderingStrategies.MYBATIS3);
    }

    private int executeWithAudit(T entity, List<AuditFillHandler> handlers, boolean insert, IntSupplier action) {
        Map<T, List<AuditFillHandler>> filled = new IdentityHashMap<>();
        Throwable failure = null;
        try {
            fillHandlers(entity, handlers, insert, filled);
            return action.getAsInt();
        } catch (RuntimeException | Error e) {
            failure = e;
            throw e;
        } finally {
            afterWriteHandlers(filled, failure);
        }
    }

    private void fillHandlers(T entity, List<AuditFillHandler> handlers, boolean insert,
            Map<T, List<AuditFillHandler>> filled) {
        List<AuditFillHandler> completed = filled.computeIfAbsent(entity, ignored -> new ArrayList<>());
        for (AuditFillHandler handler : handlers) {
            if (insert) {
                handler.fillInsert(entity, metadata());
            } else {
                handler.fillUpdate(entity, metadata());
            }
            completed.add(handler);
        }
    }

    private void afterWriteHandlers(Map<T, List<AuditFillHandler>> filled, Throwable failure) {
        Throwable cleanupFailure = null;
        for (Map.Entry<T, List<AuditFillHandler>> entry : filled.entrySet()) {
            List<AuditFillHandler> handlers = entry.getValue();
            for (int i = handlers.size() - 1; i >= 0; i--) {
                try {
                    handlers.get(i).afterWrite(entry.getKey(), metadata());
                } catch (RuntimeException | Error e) {
                    if (cleanupFailure == null) {
                        cleanupFailure = e;
                    } else {
                        cleanupFailure.addSuppressed(e);
                    }
                }
            }
        }
        if (cleanupFailure != null) {
            if (failure != null) {
                failure.addSuppressed(cleanupFailure);
            } else if (cleanupFailure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            } else if (cleanupFailure instanceof Error error) {
                throw error;
            }
        }
    }

    /** 合并全局过滤与调用方条件，COUNT 和数据查询必须使用本方法。 */
    private List<AndOrCriteriaGroup> combinedCriteria(QuerySpec querySpec) {
        List<AndOrCriteriaGroup> values = new ArrayList<>();
        if (!querySpec.criteria().isEmpty()) {
            values.add(SqlBuilder.and(SqlBuilder.group(querySpec.criteria())));
        }
        List<AndOrCriteriaGroup> filters = getGlobalFilters();
        if (!filters.isEmpty()) {
            values.add(SqlBuilder.and(SqlBuilder.group(filters)));
        }
        return values;
    }

    private long count(QuerySpec querySpec) {
        var builder = SqlBuilder.countFrom(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        var whereBuilder = builder.where();
        List<AndOrCriteriaGroup> criteria = combinedCriteria(querySpec);
        if (!criteria.isEmpty()) {
            whereBuilder.and(criteria);
        }
        return doExecuteCount(builder.build().render(RenderingStrategies.MYBATIS3));
    }

    private List<T> select(QuerySpec querySpec, long offset, long limit) {
        var builder = SqlBuilder.select(columns()).from(table());
        builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        var whereBuilder = builder.where();
        List<AndOrCriteriaGroup> criteria = combinedCriteria(querySpec);
        if (!criteria.isEmpty()) {
            whereBuilder.and(criteria);
        }
        var queryDsl = querySpec.hasOrder() ? builder.orderBy(querySpec.orderBy()) : builder;
        return doExecuteSelectMany(queryDsl.limit(limit).offset(offset).build().render(RenderingStrategies.MYBATIS3));
    }

    private int insertBatchColumns(Collection<T> entities, List<ColumnMetadata> columns) {
        return MyBatis3Utils.insertMultiple(this::doExecuteInsertMultiple, entities, table(),
                (MultiRowInsertDSL<T> c) -> {
                    for (ColumnMetadata colMeta : columns) {
                        c.map((SqlColumn<Object>) colMeta.column()).toProperty(colMeta.field().getName());
                    }
                    return c;
                });
    }

    private void rejectVersionBypass(String method) {
        if (metadata().versionColumn().isPresent()) {
            throw new MyBatisPureException(method + " 不能绕过Pure @Version，请使用 updateByIdWithVersion");
        }
    }

    // ==========================================
    // 6. DTO 转换快捷查询 (DTO Mapping)
    // ==========================================

    /**
     * 全表删除记录，支持逻辑删除
     * @param whereApplier WHERE 条件构造器
     * @return 影响行数
     */
    default int deleteAll(WhereApplier whereApplier) {
        if (metadata().logicDeleteColumn().isPresent()) {
            var colMeta = metadata().logicDeleteColumn().get();
            var builder = SqlBuilder.update(table());
            builder.set((SqlColumn<Object>) colMeta.column()).equalTo(colMeta.logicDeletedValue());

            var whereBuilder = builder.where();
            List<AndOrCriteriaGroup> criteria = new ArrayList<>();
            if (whereApplier != null) {
                SqlCriterion userCriterion = groupedCriterion(whereApplier.initialCriterion(), whereApplier.subCriteria());
                if (userCriterion != null) {
                    criteria.add(SqlBuilder.and(userCriterion));
                }
            }
            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (!filters.isEmpty()) {
                criteria.add(SqlBuilder.and(SqlBuilder.group(filters)));
            }
            if (!criteria.isEmpty()) {
                whereBuilder.and(criteria);
            }
            return doExecuteUpdateAll(builder.build().render(RenderingStrategies.MYBATIS3));
        } else {
            var builder = SqlBuilder.deleteFrom(table());
            builder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));

            var whereBuilder = builder.where();
            List<AndOrCriteriaGroup> criteria = new ArrayList<>();
            if (whereApplier != null) {
                SqlCriterion userCriterion = groupedCriterion(whereApplier.initialCriterion(), whereApplier.subCriteria());
                if (userCriterion != null) {
                    criteria.add(SqlBuilder.and(userCriterion));
                }
            }
            List<AndOrCriteriaGroup> filters = getGlobalFilters();
            if (!filters.isEmpty()) {
                criteria.add(SqlBuilder.and(SqlBuilder.group(filters)));
            }
            if (!criteria.isEmpty()) {
                whereBuilder.and(criteria);
            }
            return doExecuteDeleteAll(builder.build().render(RenderingStrategies.MYBATIS3));
        }
    }

    /**
     * 根据条件查询单条记录并转换为指定 DTO 类型
     * @param targetClass 目标 DTO 类
     * @param whereApplier WHERE 条件构造器
     * @param <R> 目标 DTO 泛型
     * @return DTO 对象（Optional 包装）
     */
    default <R> Optional<R> selectOneAs(Class<R> targetClass,
                                        Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier) {
        Optional<T> entityOpt = this.selectOne(whereApplier);
        return entityOpt.map(entity -> SpiManager.getDtoMapperHandler().convert(entity, targetClass));
    }

    /**
     * 根据条件查询多条记录并转换为指定 DTO 类型列表
     * @param targetClass 目标 DTO 类
     * @param whereApplier WHERE 条件构造器
     * @param <R> 目标 DTO 泛型
     * @return DTO 列表
     */
    default <R> List<R> selectAsList(Class<R> targetClass,
                                     Consumer<QueryExpressionDSL<SelectModel>.QueryExpressionWhereBuilder> whereApplier) {
        List<T> entities = this.select(whereApplier);
        if (entities == null || entities.isEmpty()) {
            return Collections.emptyList();
        }
        return SpiManager.getDtoMapperHandler().convertList(entities, targetClass);
    }

    /**
     * 根据主键查询单条记录并转换为指定 DTO 类型
     * @param id 主键值
     * @param targetClass 目标 DTO 类
     * @param <R> 目标 DTO 泛型
     * @return DTO 对象（Optional 包装）
     */
    default <R> Optional<R> selectByIdAs(Object id, Class<R> targetClass) {
        Optional<T> entityOpt = this.selectById(id);
        return entityOpt.map(entity -> SpiManager.getDtoMapperHandler().convert(entity, targetClass));
    }

}
