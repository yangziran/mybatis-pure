package cn.kunter.mybatis.pure.query;

/** 交互页面分页请求；批量导出请使用 BatchQueryRequest，不共用页面上限。 */
public record PageRequest(long pageNo, long pageSize, boolean countTotal, long maxPageSize) {

    public static final long DEFAULT_MAX_PAGE_SIZE = 100;

    public PageRequest {
        if (pageNo < 1) {
            throw new IllegalArgumentException("页码必须从1开始");
        }
        if (pageSize < 1 || maxPageSize < 1 || pageSize > maxPageSize) {
            throw new IllegalArgumentException("每页条数必须为正数且不能超过本场景上限");
        }
    }

    public static PageRequest of(long pageNo, long pageSize) {
        return of(pageNo, pageSize, true);
    }

    public static PageRequest of(long pageNo, long pageSize, boolean countTotal) {
        return new PageRequest(pageNo, pageSize, countTotal, DEFAULT_MAX_PAGE_SIZE);
    }

    public static PageRequest withMaxPageSize(long pageNo, long pageSize, boolean countTotal, long maxPageSize) {
        return new PageRequest(pageNo, pageSize, countTotal, maxPageSize);
    }

    public long offset() {
        try {
            return Math.multiplyExact(pageNo - 1, pageSize);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("分页偏移量超出long范围", e);
        }
    }
}
