package cn.kunter.common.tools.mybatis;

import cn.kunter.common.tools.json.JSON;
import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableField;
import cn.kunter.mybatis.pure.annotation.TableId;
import cn.kunter.mybatis.pure.core.BaseMapperPure;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure JSON 写入集成测试，仅通过原生 JDBC 校验数据库文本。 */
class JsonTypeHandlerPureIntegrationTests {

    private SqlSession sqlSession;

    private JsonEntityMapper mapper;

    @BeforeEach
    void openDatabase() throws SQLException {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:pure_json;MODE=MySQL");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        Environment environment = new Environment("pure-json-test", new JdbcTransactionFactory(), dataSource);
        Configuration configuration = new Configuration(environment);
        configuration.addMapper(JsonEntityMapper.class);
        sqlSession = new SqlSessionFactoryBuilder().build(configuration).openSession(false);
        mapper = sqlSession.getMapper(JsonEntityMapper.class);
        try (Statement statement = sqlSession.getConnection().createStatement()) {
            statement.execute("""
                    create table pure_json_entity (
                      id bigint primary key,
                      detail varchar(4000),
                      details varchar(4000)
                    )
                    """);
        }
    }

    @AfterEach
    void closeDatabase() {
        if (sqlSession != null) {
            sqlSession.close();
        }
    }

    @Test
    void shouldWriteObjectAndListAsDatabaseJsonText() throws SQLException {
        JsonEntity entity = new JsonEntity();
        entity.id = 1L;
        entity.detail = new Detail("流程A", 2);
        entity.details = List.of(new Detail("张三", 30), new Detail("Alice", 25));

        assertEquals(1, mapper.insert(entity));

        try (PreparedStatement statement = sqlSession.getConnection()
                .prepareStatement("select detail, details from pure_json_entity where id = ?")) {
            statement.setLong(1, entity.id);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(JSON.toJSONString(entity.detail), result.getString("detail"));
                assertEquals(JSON.toJSONString(entity.details), result.getString("details"));
            }
        }
    }

    public interface JsonEntityMapper extends BaseMapperPure<JsonEntity> {
    }

    @Table("pure_json_entity")
    public static class JsonEntity {

        @TableId
        public Long id;
        @TableField(typeHandler = DetailTypeHandler.class)
        public Detail detail;
        @TableField(typeHandler = DetailListTypeHandler.class)
        public List<Detail> details;
    }

    public static class DetailTypeHandler extends AbstractObjectTypeHandler<Detail> {
    }

    public static class DetailListTypeHandler extends AbstractListTypeHandler<Detail> {
    }

    public record Detail(String name, Integer age) {
    }
}
