package cn.kunter.mybatis.pure.apt;

import cn.kunter.mybatis.pure.apt.processor.EntityProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 使用 JDK JavaCompiler 验证 APT 的 TypeHandler 源码生成。 */
class SupportClassGeneratorTests {

    @TempDir
    Path tempDirectory;

    private static int countOccurrences(String source, String value) {
        int count = 0;
        int index = 0;
        while ((index = source.indexOf(value, index)) >= 0) {
            count++;
            index += value.length();
        }
        return count;
    }

    @Test
    void generate_onlyExplicitHandlerAddsTypeHandlerName() throws Exception {
        Path sourceDirectory = Files.createDirectories(tempDirectory.resolve("source/example/entity"));
        Path handlerSource = Files.createDirectories(tempDirectory.resolve("source/example"))
                .resolve("PrefixTypeHandler.java");
        Files.writeString(handlerSource, """
                package example;
                
                import java.sql.CallableStatement;
                import java.sql.PreparedStatement;
                import java.sql.ResultSet;
                import java.sql.SQLException;
                import org.apache.ibatis.type.BaseTypeHandler;
                import org.apache.ibatis.type.JdbcType;
                
                public class PrefixTypeHandler extends BaseTypeHandler<String> {
                    @Override
                    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
                            throws SQLException {
                        ps.setString(i, parameter);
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
                """);
        Path entitySource = sourceDirectory.resolve("HandlerEntity.java");
        Files.writeString(entitySource, """
                package example.entity;
                
                import cn.kunter.mybatis.pure.annotation.Table;
                import cn.kunter.mybatis.pure.annotation.TableField;
                import example.PrefixTypeHandler;
                import org.apache.ibatis.type.UnknownTypeHandler;
                
                @Table("handler_entity")
                public class HandlerEntity {
                    @TableField(typeHandler = PrefixTypeHandler.class)
                    private String payload;
                
                    @TableField(typeHandler = UnknownTypeHandler.class)
                    private String explicitUnknown;
                
                    private String ordinary;
                }
                """);

        Path classesDirectory = Files.createDirectories(tempDirectory.resolve("classes"));
        Path generatedDirectory = Files.createDirectories(tempDirectory.resolve("generated"));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "测试必须在 JDK 而非 JRE 上运行");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
            Iterable<? extends JavaFileObject> sources = fileManager.getJavaFileObjects(handlerSource.toFile(),
                    entitySource.toFile());
            List<String> options = List.of("--release", "17", "-d", classesDirectory.toString(), "-s",
                    generatedDirectory.toString(), "-classpath", System.getProperty("java.class.path"));
            JavaCompiler.CompilationTask task = compiler.getTask(null, fileManager, diagnostics, options, null,
                    sources);
            task.setProcessors(List.of(new EntityProcessor()));
            assertTrue(task.call(), () -> diagnostics.getDiagnostics().toString());
        }

        Path generatedSource = generatedDirectory.resolve("example/mapper/support/HandlerEntityDynamicSqlSupport.java");
        assertTrue(Files.exists(generatedSource));
        String source = Files.readString(generatedSource);
        assertTrue(source.contains(".withTypeHandler(\"example.PrefixTypeHandler\")"), source);
        assertEquals(1, countOccurrences(source, ".withTypeHandler("), source);
        assertFalse(source.contains("UnknownTypeHandler"), source);
        assertTrue(source.contains("SqlColumn<String> explicitUnknown"), source);
        assertTrue(source.contains("SqlColumn<String> ordinary"), source);
    }
}
