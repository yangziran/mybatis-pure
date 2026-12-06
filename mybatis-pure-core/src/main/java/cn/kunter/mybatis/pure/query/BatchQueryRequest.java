package cn.kunter.mybatis.pure.query;

/** 数值主键游标批读配置，不执行 COUNT，不与交互页面分页共用100条上限。 */
public record BatchQueryRequest(long batchSize, long maxRows, long maxBatchSize) {

    public static final long DEFAULT_MAX_BATCH_SIZE = 2000;

    public BatchQueryRequest {
        if (batchSize < 1 || maxBatchSize < 1 || batchSize > maxBatchSize) {
            throw new IllegalArgumentException("批读条数必须为正数且不能超过本场景上限");
        }
        if (maxRows < 1) {
            throw new IllegalArgumentException("最大读取行数必须为正数");
        }
    }

    public static BatchQueryRequest of(long batchSize, long maxRows) {
        return new BatchQueryRequest(batchSize, maxRows, DEFAULT_MAX_BATCH_SIZE);
    }

    public static BatchQueryRequest withMaxBatchSize(long batchSize, long maxRows, long maxBatchSize) {
        return new BatchQueryRequest(batchSize, maxRows, maxBatchSize);
    }

    public BatchQueryRequest withBatchSize(long newBatchSize) {
        return new BatchQueryRequest(newBatchSize, maxRows, maxBatchSize);
    }
}
