package cn.kunter.common.tools.mybatis;

import cn.kunter.common.tools.json.JSON;
import cn.kunter.common.tools.json.JsonException;
import cn.kunter.common.tools.json.codec.Jackson3JsonCodec;
import cn.kunter.common.tools.json.codec.JacksonJsonCodec;
import cn.kunter.common.tools.json.codec.JsonCodec;
import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JSON 类型处理器单元测试 覆盖 Jackson 2/3、JDBC 三种读取路径、泛型/Map 与异常信息脱敏
 */
class JsonTypeHandlerTests {

    private JsonCodec originalCodec;

    static Stream<Arguments> jsonCodecs() {
        return Stream.of(Arguments.of("Jackson2", JacksonJsonCodec.createDefault()),
                Arguments.of("Jackson3", Jackson3JsonCodec.createDefault()));
    }

    private static ResultSet resultSet(String value) {return jdbcStringStub(ResultSet.class, value);}

    private static CallableStatement callableStatement(String value) {
        return jdbcStringStub(CallableStatement.class, value);
    }

    private static <T> T jdbcStringStub(Class<T> jdbcType, String value) {
        return jdbcType.cast(Proxy.newProxyInstance(jdbcType.getClassLoader(), new Class<?>[]{jdbcType},
                (proxy, method, args) -> {
                    if ("getString".equals(method.getName()) && args != null && args.length == 1) {return value;}
                    throw new UnsupportedOperationException("测试桩不支持方法: " + method.getName());
                }));
    }

    @BeforeEach
    void captureCodec() {originalCodec = JSON.getCodec();}

    @AfterEach
    void restoreCodec() {
        JSON.bindCodec(originalCodec);
        assertSame(originalCodec, JSON.getCodec());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("jsonCodecs")
    void shouldWriteAndReadListThroughAllJdbcPaths(String engine, JsonCodec codec) throws SQLException {
        JSON.bindCodec(codec);
        SampleListTypeHandler handler = new SampleListTypeHandler();
        List<Sample> expected = List.of(new Sample("张三", 30, LocalDate.of(1996, 2, 29)),
                new Sample("Alice", 25, LocalDate.of(2001, 7, 8)));
        PreparedStatementStub statement = new PreparedStatementStub();

        handler.setNonNullParameter(statement.proxy(), 3, expected, JdbcType.VARCHAR);

        assertEquals(3, statement.parameterIndex);
        assertNotNull(statement.value);
        assertEquals(expected, JSON.parseArray(statement.value, Sample.class));
        assertAll(
                () -> assertEquals(expected, handler.getNullableResult(resultSet(statement.value), "payload")),
                () -> assertEquals(expected, handler.getNullableResult(resultSet(statement.value), 1)),
                () -> assertEquals(expected, handler.getNullableResult(callableStatement(statement.value), 2)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("jsonCodecs")
    void shouldWriteAndReadGenericMapThroughAllJdbcPaths(String engine, JsonCodec codec) throws SQLException {
        JSON.bindCodec(codec);
        MapTypeHandler handler = new MapTypeHandler();
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("name", "流程A");
        expected.put("enabled", true);
        expected.put("thresholds", List.of(10, 20));
        expected.put("metadata", Map.of("owner", "风险部", "level", 2));
        expected.put("optional", null);
        PreparedStatementStub statement = new PreparedStatementStub();

        handler.setNonNullParameter(statement.proxy(), 4, expected, JdbcType.VARCHAR);

        assertEquals(4, statement.parameterIndex);
        assertNotNull(statement.value);
        assertEquals(expected, JSON.parseObject(statement.value, Map.class));
        assertAll(
                () -> assertEquals(expected, handler.getNullableResult(resultSet(statement.value), "payload")),
                () -> assertEquals(expected, handler.getNullableResult(resultSet(statement.value), 1)),
                () -> assertEquals(expected, handler.getNullableResult(callableStatement(statement.value), 2)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("jsonCodecs")
    void shouldReturnNullForNullEmptyAndBlankDatabaseValues(String engine, JsonCodec codec) {
        JSON.bindCodec(codec);
        SampleListTypeHandler listHandler = new SampleListTypeHandler();
        SampleTypeHandler objectHandler = new SampleTypeHandler();

        for (String value : new String[]{null, "", " \t\r\n"}) {
            assertAll(
                    () -> assertNull(listHandler.getNullableResult(resultSet(value), "payload")),
                    () -> assertNull(listHandler.getNullableResult(resultSet(value), 1)),
                    () -> assertNull(listHandler.getNullableResult(callableStatement(value), 2)),
                    () -> assertNull(objectHandler.getNullableResult(resultSet(value), "payload")),
                    () -> assertNull(objectHandler.getNullableResult(resultSet(value), 1)),
                    () -> assertNull(objectHandler.getNullableResult(callableStatement(value), 2)));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("jsonCodecs")
    void shouldPropagateJsonErrorsWithoutLeakingDatabaseValues(String engine, JsonCodec codec) {
        JSON.bindCodec(codec);
        String invalidObject = "{\"secret\":\"top-secret\",}";
        String invalidArray = "[{\"name\":\"top-secret\",}]";

        JsonException objectException = assertThrows(JsonException.class,
                () -> new SampleTypeHandler().getNullableResult(resultSet(invalidObject), "payload"));
        JsonException listException = assertThrows(JsonException.class,
                () -> new SampleListTypeHandler().getNullableResult(resultSet(invalidArray), "payload"));

        assertNoPayloadLeakage(objectException, invalidObject);
        assertNoPayloadLeakage(listException, invalidArray);
    }

    private void assertNoPayloadLeakage(JsonException exception, String rawValue) {
        assertNotNull(exception.getMessage());
        assertFalse(exception.getMessage().contains(rawValue));
        assertFalse(exception.getMessage().contains("top-secret"));
        assertFalse(exception.getMessage().contains("secret"));
        assertFalse(exception.getMessage().contains("Source:"));
    }

    /** PreparedStatement 手写代理桩，仅记录 setString 调用 */
    private static final class PreparedStatementStub {

        private int parameterIndex = -1;

        private String value;

        private PreparedStatement proxy() {
            return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                    new Class<?>[]{PreparedStatement.class}, (proxy, method, args) -> {
                        if ("setString".equals(method.getName()) && args != null && args.length == 2) {
                            parameterIndex = (Integer) args[0];
                            value = (String) args[1];
                            return null;
                        }
                        throw new UnsupportedOperationException("测试桩不支持方法: " + method.getName());
                    });
        }

    }

    private static final class SampleListTypeHandler extends AbstractListTypeHandler<Sample> {

    }

    private static final class SampleTypeHandler extends AbstractObjectTypeHandler<Sample> {

    }

    private static final class MapTypeHandler extends AbstractObjectTypeHandler<Map<String, Object>> {

    }

    private record Sample(String name, Integer age, LocalDate birthday) {

    }

}
