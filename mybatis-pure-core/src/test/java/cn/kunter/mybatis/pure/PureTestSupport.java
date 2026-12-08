package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.annotation.LogicDelete;
import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableId;
import cn.kunter.mybatis.pure.annotation.Version;
import cn.kunter.mybatis.pure.core.BaseMapperPure;
import cn.kunter.mybatis.pure.spi.DtoMapperHandler;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** H2 MySQL 模式的 Pure 公共测试基座。 */
public abstract class PureTestSupport {

    private static final AtomicInteger DATABASE_SEQUENCE = new AtomicInteger();

    protected SqlSession sqlSession;
    protected PureEntityMapper mapper;

    @BeforeEach
    void openPureDatabase() throws SQLException {
        String database = "pure_" + DATABASE_SEQUENCE.incrementAndGet();
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + database + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        Environment environment = new Environment("pure-test", new JdbcTransactionFactory(), dataSource);
        Configuration configuration = new Configuration(environment);
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(PureEntityMapper.class);
        configuration.addMapper(PureNoVersionEntityMapper.class);
        configuration.addMapper(StringIdEntityMapper.class);
        SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(configuration);
        sqlSession = factory.openSession(false);
        mapper = sqlSession.getMapper(PureEntityMapper.class);
        try (Statement statement = sqlSession.getConnection().createStatement()) {
            statement.execute("""
                    create table pure_entity (
                      id bigint primary key,
                      tenant varchar(16) not null,
                      name varchar(64) not null,
                      amount decimal(18,2),
                      status int not null,
                      deleted int not null default 1,
                      version int not null default 0,
                      note varchar(64) default 'DB_DEFAULT',
                      created_at timestamp default current_timestamp
                    )
                    """);
            statement.execute("""
                    create table pure_string_id_entity (
                      id varchar(64) primary key,
                      name varchar(64)
                    )
                    """);
        }
    }

    @AfterEach
    void closePureDatabase() {
        if (sqlSession != null) {
            sqlSession.close();
        }
    }

    protected PureEntity entity(long id, String tenant, String name) {
        PureEntity entity = new PureEntity();
        entity.id = id;
        entity.tenant = tenant;
        entity.name = name;
        entity.amount = BigDecimal.TEN;
        entity.status = 0;
        entity.deleted = 1;
        entity.version = 0;
        entity.createdAt = new Date();
        return entity;
    }

    protected long countAll() throws SQLException {
        try (Statement statement = sqlSession.getConnection().createStatement();
             var result = statement.executeQuery("select count(1) from pure_entity")) {
            result.next();
            return result.getLong(1);
        }
    }

    protected String noteOf(long id) throws SQLException {
        try (var statement = sqlSession.getConnection().prepareStatement("select note from pure_entity where id=?")) {
            statement.setLong(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getString(1) : null;
            }
        }
    }

    public interface PureEntityMapper extends BaseMapperPure<PureEntity> {
    }

    public interface PureNoVersionEntityMapper extends BaseMapperPure<PureNoVersionEntity> {
    }

    public interface StringIdEntityMapper extends BaseMapperPure<StringIdEntity> {
    }

    @Table("pure_entity")
    public static class PureEntity {

        @TableId
        public Long id;
        public String tenant;
        public String name;
        public BigDecimal amount;
        public Integer status;
        @LogicDelete
        public Integer deleted;
        @Version
        public Integer version;
        public String note;
        public Date createdAt;
    }

    @Table("pure_entity")
    public static class PureNoVersionEntity {

        @TableId
        public Long id;
        public String name;
        public Integer status;
    }

    @Table("pure_string_id_entity")
    public static class StringIdEntity {

        @TableId
        public String id;
        public String name;
    }

    public static class PureDto {

        public Long id;
        public String name;
    }

    /** 测试 DTO SPI，避免引入任何具体对象映射框架。 */
    public static class PureDtoMapperHandler implements DtoMapperHandler {

        @Override
        public <T, D> D convert(T source, Class<D> targetClass) {
            if (!(source instanceof PureEntity entity) || targetClass != PureDto.class) {
                throw new IllegalArgumentException("测试转换器只支持PureEntity到PureDto");
            }
            PureDto dto = new PureDto();
            dto.id = entity.id;
            dto.name = entity.name;
            return targetClass.cast(dto);
        }

        @Override
        public <T, D> List<D> convertList(List<T> sourceList, Class<D> targetClass) {
            return sourceList.stream().map(item -> convert(item, targetClass)).toList();
        }
    }
}
