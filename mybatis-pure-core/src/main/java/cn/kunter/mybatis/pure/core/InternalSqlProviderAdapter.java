package cn.kunter.mybatis.pure.core;

import org.mybatis.dynamic.sql.delete.render.DeleteStatementProvider;
import org.mybatis.dynamic.sql.insert.render.InsertStatementProvider;
import org.mybatis.dynamic.sql.insert.render.MultiRowInsertStatementProvider;
import org.mybatis.dynamic.sql.select.render.SelectStatementProvider;
import org.mybatis.dynamic.sql.update.render.UpdateStatementProvider;
import org.mybatis.dynamic.sql.util.SqlProviderAdapter;

import java.util.function.Supplier;

/**
 * 仅允许 BaseMapperPure 默认 CRUD 方法使用的 SQL Provider 适配器。
 * 保护位于真实 Provider 执行点，业务直接调用任何 Provider 原语都不能绕过。
 */
public final class InternalSqlProviderAdapter extends SqlProviderAdapter {

    private static final ThreadLocal<Integer> EXECUTION_DEPTH = new ThreadLocal<>();

    public InternalSqlProviderAdapter() {
    }

    static <R> R executeInternal(Supplier<R> action) {
        Integer currentDepth = EXECUTION_DEPTH.get();
        int depth = currentDepth == null ? 0 : currentDepth;
        EXECUTION_DEPTH.set(depth + 1);
        try {
            return action.get();
        } finally {
            if (depth == 0) {
                EXECUTION_DEPTH.remove();
            } else {
                EXECUTION_DEPTH.set(depth);
            }
        }
    }

    private static void requireInternalExecution() {
        Integer depth = EXECUTION_DEPTH.get();
        if (depth == null || depth == 0) {
            throw new IllegalStateException("【安全阻断】Provider 原语仅限 BaseMapperPure 默认 CRUD 方法内部调用");
        }
    }

    public String insert(InsertStatementProvider<?> statement) {
        requireInternalExecution();
        return super.insert(statement);
    }

    public String insertMultiple(MultiRowInsertStatementProvider<?> statement) {
        requireInternalExecution();
        return super.insertMultiple(statement);
    }

    public String select(SelectStatementProvider statement) {
        requireInternalExecution();
        return super.select(statement);
    }

    public String update(UpdateStatementProvider statement) {
        requireInternalExecution();
        return super.update(statement);
    }

    public String delete(DeleteStatementProvider statement) {
        requireInternalExecution();
        return super.delete(statement);
    }

}
