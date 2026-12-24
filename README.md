<div align="center">
  <h1>MyBatis-Pure</h1>
  <p><strong>一个基于 MyBatis Dynamic SQL 的现代化、高性能、强类型混合架构持久层增强框架。</strong></p>

  <!-- Badges -->
  <p>
    <a href="https://github.com/yangziran/mybatis-pure/packages"><img src="https://img.shields.io/badge/GitHub%20Packages-v1.0.0-blue.svg" alt="GitHub Packages"></a>
    <a href="https://github.com/mybatis/mybatis-3"><img src="https://img.shields.io/badge/MyBatis-3.5.19-green.svg" alt="MyBatis Version"></a>
    <a href="https://spring.io/projects/spring-boot"><img src="https://img.shields.io/badge/Spring%20Boot-4.1.x-brightgreen.svg" alt="Spring Boot Version"></a>
    <a href="https://github.com/mybatis/mybatis-dynamic-sql"><img src="https://img.shields.io/badge/MyBatis%20Dynamic%20SQL-2.0.x-blue.svg" alt="Dynamic SQL"></a>
    <a href="https://www.oracle.com/java/"><img src="https://img.shields.io/badge/JDK-17%2B-orange.svg" alt="JDK 17+"></a>
    <img src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" alt="License">
  </p>
</div>

---

## 🌟 背景与痛点

传统的 MyBatis 虽然灵活，但开发者在日常开发中面临着几个痛点：

1. **魔法字符串泛滥**：XML 或注解中的列名、条件容易拼错，重构时难以获得编译期检查。
2. **重复的样板代码**：即使使用 MyBatis Dynamic SQL 官方写法，也需要手动编写大量表字段常量类。
3. **侵入性较强**：如 MyBatis-Plus 虽然功能丰富，但存在 `IService` 的过度侵入业务层，以及运行期的隐性风险。

## ✨ 我们的解决方案：混合架构

**MyBatis-Pure** 采用独特的**「混合架构 (Hybrid Architecture)」**，完美融合了 **APT 编译期生成（零开销、绝对类型安全）** 与
**运行期动态增强（防重守底、全自动转化）** 的双重优势：

- **🚫 零魔法字符串**：APT 自动在编译期为您生成强类型列名常量。
- **🛡️ 极致的安全防线**：拦截一切无 `WHERE` 条件的危险更新与删除，自动织入逻辑删除和数据权限约束。
- **⚡ 丝滑的增量更新**：只需一行 `updateById`，自动扫描非空字段生成 `Selective Update` 语句。
- **📦 双泛型中台基座**：`BaseMapperPure<Entity>` 动态推断，利用 `selectAsList(Dto.class)` 方法彻底抹平 Entity 到 DTO
  的样板转换。
- **🔌 Spring 原生集成**：通过 SPI 与 Spring `ApplicationContext` 的底层握手，轻松扩展审计与数据过滤。

> 深度了解框架的设计思想：[MyBatis-Pure 核心架构演进与设计哲学](docs/architecture.md)

## 📖 快速上手 (Quick Start)

### 1. 配置仓库 (JitPack 或 GitHub Packages)

为了方便开源社区使用，我们首推 **JitPack**，零门槛无需配置 Token；若您在公司内部或希望使用正式发布包，也可选择 GitHub
Packages。

**选项 A: 使用 JitPack (推荐，零门槛)**
在您的 `pom.xml` 中添加 JitPack 仓库：

```xml

<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>
```

**选项 B: 使用 GitHub Packages**

```xml

<repositories>
    <repository>
        <id>github</id>
        <name>GitHub Packages</name>
        <url>https://maven.pkg.github.com/yangziran/mybatis-pure</url>
    </repository>
</repositories>
```

> ⚠️ **注意**：使用 GitHub Packages 需要在本地的 `~/.m2/settings.xml` 中配置包含 `read:packages` 权限的 GitHub PAT。

> **⚠️ 排障（`RFC9457Payload` 报错）**：阿里云制品库对**不存在的文件**一律返回 RFC 9457 错误响应（而非标准 404），新版 Maven
> Resolver 会将其视为硬错误直接中断构建。本项目有两类发作场景：
>
> 1. **构建/依赖解析阶段**（`Could not transfer artifact cn.kunter.common:{common-json|common-security}:pom ... RFC9457Payload`）：
>    本框架依赖 common-tools 的 `0.0.1-SNAPSHOT`，说明对应构件**尚未发布到阿里云私服**。正确解法是先到 common-tools 仓库按依赖顺序
>    发布底层模块（common-utils → common-json → common-security），而不是加参数绕过——绕过只会让报错变成标准 404，构建依旧失败。
>
> 2. **发布阶段**（`Could not transfer metadata .../maven-metadata.xml ... RFC9457Payload`）：`maven-metadata.xml` 由客户端在
>    deploy 时生成上传，新构件远端没有 metadata 时**首次发布**会命中。首发时追加参数
>    `-Daether.transport.http.sendRfc9457Accept=false` 绕过（对已发布过的模块无副作用，首发成功后无需再携带）：
>
>    ```powershell
>    # 新模块首发失败后续跑（-rf 从失败模块继续）
>    mvn deploy -DskipTests -rf :mybatis-pure-core "-Daether.transport.http.sendRfc9457Accept=false"
>
>    # 或整仓首发
>    mvn clean deploy -DskipTests "-Daether.transport.http.sendRfc9457Accept=false"
>    ```
>
>    **注意**：PowerShell 会把含 `.` 的 `-D` 参数拆开（报 `Unknown lifecycle phase ".transport..."`），整个参数必须加引号；
>    CMD / Bash 下不加也能解析，建议统一带引号。

### 2. 引入依赖与构建配置

首先，引入运行时增强基座：
```xml
<!-- 引入运行时增强基座与 Spring Boot 自动装配 -->
<dependency>
    <groupId>cn.kunter.mybatis-pure</groupId>
    <artifactId>mybatis-pure-spring-boot-starter</artifactId>
    <version>1.0.0</version> <!-- 使用 JitPack 时，可替换为 GitHub 上最新的 Release Tag (如 v1.0.0) -->
</dependency>
```

接着，在您的 `build` 节点中配置 `maven-compiler-plugin`，将 APT 引擎挂载到编译器的处理器路径中（这种方式完全不会污染业务代码的 Classpath）：
```xml
<build>
    <plugins>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-compiler-plugin</artifactId>
            <configuration>
                <annotationProcessorPaths>
                    <path>
                        <groupId>cn.kunter.mybatis-pure</groupId>
                        <artifactId>mybatis-pure-apt</artifactId>
                        <version>1.0.0</version>
                    </path>
                </annotationProcessorPaths>
            </configuration>
        </plugin>
    </plugins>
</build>
```

### 3. 配置 IDE（以 IntelliJ IDEA 为例）

由于本框架依赖 Java 原生的编译期注解处理器 (APT) 生成代码，请务必开启 IDE 的对应功能，否则会导致找不到生成的常量类：

1. 打开 IDEA 设置：`Settings (Preferences)` -> `Build, Execution, Deployment` -> `Compiler` -> `Annotation Processors`
2. 勾选 **`Enable annotation processing`** 即可。

### 4. 定义纯净的实体类 (Entity)

框架极度克制，无需继承任何基类，只需打上相关注解即可：

```java
package com.example.entity;

import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableId;
import cn.kunter.mybatis.pure.annotation.LogicDelete;

@Table("sys_user")
public class User {

    @TableId(autoIncrement = true)
    private Long id;

    private String username;

    // 标记逻辑删除，框架将全自动织入该条件
    @LogicDelete
    private Integer isDeleted;
}
```

> 💡 *编译代码后，APT 会自动生成 `UserDynamicSqlSupport` 类（内含强类型的 `SqlColumn` 常量）。
> 生成包名规则：实体包以 `.entity/.model/.domain/.pojo` 结尾时替换为同级 `.mapper.support`
> （如 `com.example.entity` → `com.example.mapper.support`），以 `.eo` 结尾时替换为 `.dao.support`，
> 其他情况在实体包后追加 `.mapper.support`。*

### 5. 定义 Mapper 接口

继承 `BaseMapperPure<T>`：

```java
package com.example.mapper;

import com.example.entity.User;
import cn.kunter.mybatis.pure.core.BaseMapperPure;

public interface UserMapper extends BaseMapperPure<User> {
    // 零手写！已自动拥有带全局安全拦截功能的全套 CRUD 与 DTO 转换能力
}
```

引入 `mybatis-pure-spring-boot-starter` 后，框架会在 Spring Boot 自动配置包（默认即启动类所在包及其子包）下自动扫描所有继承 `BaseMapperPure` 的接口，同时也兼容扫描标注 `@Mapper` 的普通 MyBatis 接口，无需手动添加 `@MapperScan`，接口上的 `@Mapper` 注解可写可不写。
若应用显式声明了 `@MapperScan`（例如多数据源需要分别绑定不同的 `SqlSessionTemplate`），Pure 会自动退让并以业务指定的扫描配置为准。
与 MyBatis-Plus 共存时，Pure 的扫描器会先于 MyBatis 官方与 MyBatis-Plus 的默认扫描器注册并统一接管扫描（同时识别 `BaseMapperPure` 与 `@Mapper`），避免它们的扫描器先注册后导致无 `@Mapper` 的 Pure 接口漏扫。

### 6. 极致优雅的业务调用

#### 6.1 强类型复杂查询

利用 APT 生成的常量配合 DSL，彻底告别拼写错误：

```java
package com.example.service;

import com.example.entity.UserDto;
import com.example.mapper.UserMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

import static com.example.entity.support.UserDynamicSqlSupport.*;
import static org.mybatis.dynamic.sql.SqlBuilder.*;

@Service
public class UserService {

    @Autowired
    private UserMapper userMapper;

    public List<UserDto> getActiveUsers(String targetName) {
        // 引擎自动完成：
        // 1. Where 强类型安全拼接
        // 2. 全自动追加逻辑删除约束
        // 3. User 查出后无缝转换为 UserDto 列表
        return userMapper.selectAsList(UserDto.class,
                c -> c.and(username, isLike("%" + targetName + "%")));
    }
}
```

#### 6.2 智能增量更新 (Selective Update)

不再需要手写繁杂的 `if-null` 判空拼接：

```java
public void updateUsername(Long userId, String newName) {
    User user = new User();
    user.setId(userId);
    user.setUsername(newName);

    // 引擎自动完成：
    // 1. 自动过滤掉未赋值的字段，仅拼接 set username = ?
    // 2. 自动加上 where id = ?
    // 3. 自动注入拦截约束，确保您无法更新已逻辑删除的数据
    userMapper.updateById(user);
}
```

#### 6.3 显式乐观锁与悲观锁

- 实体版本字段使用 Pure `@Version`；`updateByIdWithVersion(entity)` 以主键和旧版本为条件，成功时写入下一版本，冲突返回0；
- 需要显式清空可空列时使用 `updateByIdAllWithVersion(entity)`，它同样执行旧版本校验，但会写入非主键字段的 null；
- 带 Pure `@Version` 的实体调用普通 `updateById/updateByIdAll` 会直接失败，防止绕过版本条件；
- 悲观锁使用 `selectByIdForUpdate(id)`，必须在事务内调用；不要虚构 `UPDATE ... FOR UPDATE` 语法。

#### 6.4 页面分页与游标批读

```java
QuerySpec query = QuerySpec.empty()
        .and(username, isLikeWhenPresent(keyword))
        .orderBy(id.descending());

PageResult<User> page = userMapper.selectPage(query, PageRequest.of(1, 20));
```

- 页面默认最大100条，可通过 `PageRequest.withMaxPageSize` 按场景覆盖；COUNT 可关闭，未执行 COUNT 时 `total=null`；
- COUNT 与数据查询共享 `QuerySpec` 和全局过滤条件；页面必须提供排序，建议追加唯一主键兜底；
- 批量导出使用 `BatchQueryRequest`，默认单批上限2000，不与页面100条共用；`processBatches` 使用数值主键游标、最大总行数和回调处理，不执行 COUNT。

#### 6.5 批量插入与数据库默认值

- `insertBatch` 保留原有全列映射语义；
- `insertBatchSelective` 按非空列分组并分批执行，避免 null 覆盖数据库 DEFAULT；默认单批500，允许在1到2000之间调整。

分页和锁均采用显式 API，不依赖 PageHelper、ThreadLocal 或全局分页拦截器。

## ⚙️ 核心注解说明

- **`@Version`**
  标记乐观锁字段。`updateByIdWithVersion` 强制使用旧版本条件并写入下一版本；普通按ID更新不得绕过。
- **`@Table`**
  标注在实体类上，用于声明数据库表。
    - `value`: 指定数据库表名。

- **`@TableId`**
  标识主键字段。
    - `autoIncrement`: 布尔值，默认为 `false`。为 `true` 时主键由数据库 AUTO_INCREMENT 生成，插入不会显式覆盖 null 主键；
      受 MyBatis Provider 机制限制，**当前不会将生成的主键回填到实体字段**，如需获取主键请按唯一业务列回查或改用应用侧 ID。

- **`@LogicDelete`**
  标识逻辑删除字段。标记该注解后，框架会在查询和更新时自动织入过滤条件，并在调用删除方法时自动转为更新逻辑删除状态。

## JSON TypeHandler 与字段加解密

### mybatis-pure-json

提供原 common-mybatis 的 `AbstractObjectTypeHandler` 与 `AbstractListTypeHandler`，Java FQCN 保持为
`cn.kunter.common.tools.mybatis.*`，用于数据库 JSON 文本与对象/集合互转。

```xml
<dependency>
    <groupId>cn.kunter.mybatis-pure</groupId>
    <artifactId>mybatis-pure-json</artifactId>
    <version>1.0.0</version>
</dependency>
```

`@TableField` 可声明字段参数使用的 TypeHandler，APT 会同步生成 `.withTypeHandler(...)`：

```java
@TableField(typeHandler = UserJsonTypeHandler.class)
private UserJson content;
```

TypeHandler 参数渲染覆盖 Pure 插入、更新及使用该列构造的条件。它不会自动创建 ResultMap，因此不能据此宣称
`BaseMapperPure.select*` 已支持自定义 Handler 自动反序列化；XML resultMap 或显式 Results 中的 JSON 读写能力保持不变。
JSON 编解码由 common-json 提供，宿主需按现有技术栈提供 Jackson 2 或 Jackson 3 引擎。

### mybatis-pure-security

提供原 common-security-mybatis/common-mybatis 的字段级落库加解密能力，原 FQCN、自动配置类名、配置前缀和
`ENC_` 协议保持不变，默认关闭：

```xml
<dependency>
    <groupId>cn.kunter.mybatis-pure</groupId>
    <artifactId>mybatis-pure-security</artifactId>
    <version>1.0.0</version>
</dependency>
```

```yaml
common:
  security:
    mybatis-encryptor:
      enabled: true
```

已验证的支持边界：

- 普通 MyBatis POJO/Map/List 参数，以及 Pure 单条插入、两种批量插入。
- Pure `updateById`、`updateByIdAll` 和乐观锁按实体更新（需要开启自动配置并提供 Spring 桥接）。
- 查询结果实体解密；普通审计先执行，加密后执行，真实 ENC_ 密文经当前上下文验证后幂等复用，伪造密文直接失败。
- Cursor 在逐行读取时解密当前实体，不提前消费结果集；存储过程输出参数需调用方显式解密。
- DSL `update/updateAll` 标量值及 SELECT/UPDATE/DELETE 的加密字段标量条件需调用方显式处理。
- 不支持加密字段的明文模糊查询；Boot 自动配置与集成测试基线为 Spring Boot 4.1.1、MyBatis Starter 4.1.0。

### 从 common-mybatis 迁移

原 common-mybatis 的 JSON 能力使用 `cn.kunter.mybatis-pure:mybatis-pure-json`，字段加解密（含原
common-security-mybatis）使用 `cn.kunter.mybatis-pure:mybatis-pure-security`。请先移除旧
common-mybatis/common-security-mybatis JAR，禁止新旧实现同时存在。

## 🛠️ SPI 扩展桥接 (Spring 生态无缝对接)

MyBatis-Pure 的所有扩展点都支持通过简单的 Spring Bean 声明直接接管（框架底层已在 `ApplicationContext` 初始化时自动打通
SPI 桥接）：

1. **自动审计填充 (`AuditFillHandler`)**：全局接管插入与更新时刻的操作人、更新时间注入。
2. **全局数据过滤 (`DataFilterHandler`)**：轻松实现租户隔离，为所有查询/修改请求自动带上 `tenant_id = ?` 条件。
3. **自定义转换器 (`DtoMapperHandler`)**：支持使用 MapStruct 或 Orika 等接管 Entity 与 DTO 间的双向转化。

## 🎯 测试与贡献

Core 已提供 H2 MySQL 模式的行为测试，覆盖元数据继承、CRUD、逻辑删除、全局过滤、审计/DTO SPI、批量默认值、乐观锁、悲观锁、页面分页和游标批读；Starter 另有 Spring 上下文桥接测试。修改公开 API 前必须先补或更新对应测试。真实 MySQL 集成仍作为独立验收环境，不用 H2 替代。

## 🎯 贡献与支持 (Contributing)

如果你发现任何 Bug 或有新的想法，欢迎提交 [Issues](https://github.com/yangziran/mybatis-pure/issues) 或提出 PR。
如果 MyBatis-Pure 帮到了你，请给个 ⭐️ Star！

## 📄 开源协议 (License)

基于 [Apache License 2.0](LICENSE) 协议开源，请放心在商业项目中使用。

---
<div align="center">
  <i>Made with ❤️ by the MyBatis-Pure Community.</i>
</div>
