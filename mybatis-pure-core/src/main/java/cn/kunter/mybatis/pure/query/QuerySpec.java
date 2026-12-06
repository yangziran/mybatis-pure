package cn.kunter.mybatis.pure.query;

import org.mybatis.dynamic.sql.AndOrCriteriaGroup;
import org.mybatis.dynamic.sql.BindableColumn;
import org.mybatis.dynamic.sql.RenderableCondition;
import org.mybatis.dynamic.sql.SortSpecification;
import org.mybatis.dynamic.sql.SqlBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 不可变查询条件，页面计数与数据查询共享同一组强类型条件。 */
public final class QuerySpec {

    private static final QuerySpec EMPTY = new QuerySpec(List.of(), List.of());

    private final List<AndOrCriteriaGroup> criteria;
    private final List<SortSpecification> orderBy;

    private QuerySpec(List<AndOrCriteriaGroup> criteria, List<SortSpecification> orderBy) {
        this.criteria = List.copyOf(criteria);
        this.orderBy = List.copyOf(orderBy);
    }

    public static QuerySpec empty() {
        return EMPTY;
    }

    public QuerySpec and(AndOrCriteriaGroup criterion) {
        List<AndOrCriteriaGroup> values = new ArrayList<>(criteria);
        values.add(Objects.requireNonNull(criterion));
        return new QuerySpec(values, orderBy);
    }

    public <T> QuerySpec and(BindableColumn<T> column, RenderableCondition<T> condition) {
        return and(SqlBuilder.and(column, condition));
    }

    public QuerySpec orderBy(SortSpecification... columns) {
        List<SortSpecification> values = new ArrayList<>(orderBy);
        values.addAll(Arrays.asList(columns));
        return new QuerySpec(criteria, values);
    }

    public QuerySpec clearOrder() {
        return new QuerySpec(criteria, List.of());
    }

    public boolean hasOrder() {
        return !orderBy.isEmpty();
    }

    public List<AndOrCriteriaGroup> criteria() {
        return criteria;
    }

    public List<SortSpecification> orderBy() {
        return orderBy;
    }
}
