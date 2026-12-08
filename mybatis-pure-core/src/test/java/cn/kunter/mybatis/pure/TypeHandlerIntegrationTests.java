package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableField;
import cn.kunter.mybatis.pure.annotation.TableId;
import cn.kunter.mybatis.pure.core.BaseMapperPure;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.metadata.MetadataCache;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.mybatis.dynamic.sql.SqlBuilder;
import org.mybatis.dynamic.sql.SqlColumn;

import java.sql.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 独立 H2 表上的 TypeHandler 参数写入与条件渲染测试。 */
class TypeHandlerIntegrationTests {

    private static TypeHandlerEntity entity(long id, String payload, String plainValue) {
        TypeHandlerEntity entity = new TypeHandlerEntity();
        entity.id = id;
        entity.payload = payload;
        entity.plainValue = plainValue;
        return entity;
    }

    private static void assertStoredValues(SqlSession sqlSession, long id, String payload, String plainValue)
            throws SQLException {
        try (PreparedStatement statement = sqlSession.getConnection()
                .prepareStatement("select payload, plain_value from pure_type_handler_entity where id = ?")) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertArrayEquals(new String[]{payload, plainValue},
                        new String[]{resultSet.getString(1), resultSet.getString(2)});
            }
        }
    }

    @Test
    void typeHandler_appliesToInsertBatchUpdateAndWhereOnly() throws Exception {
        String database = "type_handler_" + System.nanoTime();
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + database + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        Environment environment = new Environment("type-handler-test", new JdbcTransactionFactory(), dataSource);
        Configuration configuration = new Configuration(environment);
        configuration.addMapper(TypeHandlerEntityMapper.class);

        PrefixTypeHandler.instances.set(0);
        EntityMetadata metadata = MetadataCache.get(TypeHandlerEntity.class);
        assertEquals(PrefixTypeHandler.class.getName(), metadata.column("payload").typeHandler());
        assertNull(metadata.column("plainValue").typeHandler());
        assertEquals(0, PrefixTypeHandler.instances.get(), "元数据解析不得实例化处理器");

        try (SqlSession sqlSession = new SqlSessionFactoryBuilder().build(configuration).openSession(false)) {
            try (Statement statement = sqlSession.getConnection().createStatement()) {
                statement.execute("""
                        create table pure_type_handler_entity (
                          id bigint primary key,
                          payload varchar(128),
                          plain_value varchar(128)
                        )
                        """);
            }
            TypeHandlerEntityMapper mapper = sqlSession.getMapper(TypeHandlerEntityMapper.class);
            assertEquals(1, mapper.insert(entity(1L, "alpha", "first")));
            assertStoredValues(sqlSession, 1L, "PREFIX:alpha", "first");

            assertEquals(2, mapper.insertBatch(List.of(entity(2L, "bravo", "second"),
                    entity(3L, "charlie", "third"))));
            assertStoredValues(sqlSession, 2L, "PREFIX:bravo", "second");
            assertStoredValues(sqlSession, 3L, "PREFIX:charlie", "third");

            assertEquals(1, mapper.updateById(entity(1L, "delta", "changed")));
            assertStoredValues(sqlSession, 1L, "PREFIX:delta", "changed");

            @SuppressWarnings("unchecked")
            SqlColumn<String> payload = (SqlColumn<String>) metadata.column("payload").column();
            assertEquals(1, mapper.count(where -> where.and(payload, SqlBuilder.isEqualTo("delta"))));
            assertEquals(0, mapper.count(where -> where.and(payload, SqlBuilder.isEqualTo("alpha"))));
        }
    }

    public interface TypeHandlerEntityMapper extends BaseMapperPure<TypeHandlerEntity> {
    }

    /** 测试处理器仅负责参数加前缀，数据库读取断言统一使用原始 JDBC。 */
    public static class PrefixTypeHandler extends BaseTypeHandler<String> {

        private static final AtomicInteger instances = new AtomicInteger();

        public PrefixTypeHandler() {
            instances.incrementAndGet();
        }

        @Override
        public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
                throws SQLException {
            ps.setString(i, "PREFIX:" + parameter);
        }

        @Override
        public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
            return rs.getString(columnName);
        }

        @Override
        public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
            return rs.getString(columnIndex);
        }

        @Override
        public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
            return cs.getString(columnIndex);
        }
    }

    @Table("pure_type_handler_entity")
    public static class TypeHandlerEntity {

        @TableId
        public Long id;
        @TableField(typeHandler = PrefixTypeHandler.class)
        public String payload;
        public String plainValue;
    }
}
