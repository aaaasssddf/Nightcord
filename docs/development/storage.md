# 新增存储策略

[返回二次开发指南](README.md) · [管理与附件 API](../management.md)

本地目录和 S3 均可直接[通过环境变量启用](../management.md#附件存储配置)。若需要按目录分片或接入其他存储协议，扩展 [`AttachmentStorage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage/AttachmentStorage.java)。若要让评论、用户和会话使用另一种数据库，直接看[扩展关系数据库](#扩展关系数据库)。

## 存储接口的职责

[`AttachmentController`](../../src/main/java/io/github/aaaasssddf/nightcord/controller/AttachmentController.java) 将上传、下载和删除交给 [`AttachmentService`](../../src/main/java/io/github/aaaasssddf/nightcord/service/AttachmentService.java)。服务负责上传凭证、文件名、媒体检测、数量上限、可见性和事务。写入时存储策略只接收 UUID、文件流和字节数。

| 数据 | 访问路径 | 换附件存储时的处理 |
| --- | --- | --- |
| 原始附件内容 | `AttachmentStorage` → [`LocalAttachmentStorage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage/LocalAttachmentStorage.java) 或 [`S3AttachmentStorage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage/S3AttachmentStorage.java) | 按 UUID 迁移内容，再切换策略 |
| 原文件名、媒体类型、大小、所属评论 | [`AttachmentRepository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository/AttachmentRepository.java) → [`SqlAttachmentRepository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository/sql/SqlAttachmentRepository.java) | 继续使用 `attachments` 表 |
| 登录用户及游客头像 | [`AvatarService`](../../src/main/java/io/github/aaaasssddf/nightcord/service/AvatarService.java) → [`AvatarRepository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository/AvatarRepository.java) | 仍由数据库保存，不随附件迁移 |

## 声明支持的附件类别

应用启动时按 `NIGHTCORD_STORAGE_TYPE` 选定一个存储策略。[`AttachmentMedia.detect`](../../src/main/java/io/github/aaaasssddf/nightcord/service/AttachmentMedia.java) 根据文件内容确定 MIME 类型和 [`AttachmentType`](../../src/main/java/io/github/aaaasssddf/nightcord/entity/AttachmentType.java) 类别。上传服务只在该类别属于当前策略的 `supportedTypes()` 时调用 `save`。不支持的上传返回 HTTP 415，不尝试其他存储策略。

例如，图床适配器可引入 `java.util.Set` 和 `io.github.aaaasssddf.nightcord.entity.AttachmentType`，在实现类中覆盖以下方法。

```java
@Override
public Set<AttachmentType> supportedTypes() {
    return Set.of(AttachmentType.IMAGE);
}
```

旧适配器可沿用接口默认值 `IMAGE`、`AUDIO` 和 `VIDEO`。返回 `Set.of()` 可以停止新上传，已有附件仍可按原有权限下载和删除。内置本地存储能保存所有类别的字节，业务层仍只开放[可上传的附件格式](../management.md#可上传的附件格式)。单独声明 `DOCUMENT` 或 `ARCHIVE` 不会开放文档或压缩包上传。

增加具体格式时，还需扩展内容检测并核对下载响应和 [`FrontendSupport.renderMedia`](../../src/main/java/io/github/aaaasssddf/nightcord/controller/FrontendSupport.java)。例如，支持 PDF 需要提供文档下载链接并设置合适的 `Content-Disposition`，否则现有渲染逻辑会把它当成视频。

## 存储方法的约定

| 方法 | 新实现需要保证的行为 |
| --- | --- |
| `Set<AttachmentType> supportedTypes()` | 可选覆盖。返回非空引用，建议用 `Set.of(...)` 声明当前策略接受的类别。 |
| `void save(UUID id, InputStream data, long size)` | 用 UUID 作为对象键，只创建新对象。调用方管理输入流，保存时核对实际字节数，异常时清理本次写入的半成品，保留同键旧对象。 |
| `Resource open(UUID id)` | 返回 Spring 的 `Resource`。在返回前检查对象是否存在，缺失时抛 `NoSuchFileException`，服务才能转换为 404。资源须提供长度，支持重新开流，供 HEAD 和 Range 请求使用。 |
| `void delete(UUID id)` | 已删除的对象再次删除也应成功。真实读写故障用 `IOException` 报告，不能把权限错误或超时当成对象不存在。 |

## 按 UUID 前两位分目录的示例

在 [`storage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage) 中新增 `ShardedAttachmentStorage.java`。例如 `ab…` 开头的附件会写入 `<root>/ab/<完整 UUID>`。这个例子复用本地实现的长度校验、独占创建和文件读取逻辑，无需新依赖。

```java
package io.github.aaaasssddf.nightcord.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.UUID;

@AttachmentStorageAdapter(type = "sharded")
public class ShardedAttachmentStorage implements AttachmentStorage {
    private final Path root;

    public ShardedAttachmentStorage(@Value("${nightcord.storage.root}") String root) {
        if (root.isBlank()) throw new IllegalArgumentException("附件目录不能为空");
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    private LocalAttachmentStorage shard(UUID id) {
        Path directory = root.resolve(id.toString().substring(0, 2));
        return new LocalAttachmentStorage(directory.toString());
    }

    @Override
    public void save(UUID id, InputStream data, long size) throws IOException {
        shard(id).save(id, data, size);
    }

    @Override
    public Resource open(UUID id) throws IOException {
        return shard(id).open(id);
    }

    @Override
    public void delete(UUID id) throws IOException {
        shard(id).delete(id);
    }
}
```

[`@AttachmentStorageAdapter`](../../src/main/java/io/github/aaaasssddf/nightcord/storage/AttachmentStorageAdapter.java) 组合了 Spring 组件注册和配置条件。[`application.yml`](../../src/main/resources/application.yml) 将 `NIGHTCORD_STORAGE_TYPE` 绑定到 `nightcord.storage.type`。内置 `local` 处理缺省配置，扩展实现保留默认的 `matchIfMissing=false`。每次启动只初始化选中的实现。配置值未匹配或同一值匹配多个实现时，服务无法唯一注入存储，启动会失败。

示例的 `new LocalAttachmentStorage(...)` 是内部委托，不会向 Spring 重复注册。使用远程客户端时，通过构造器注入客户端，在存储实现中完成 API 转换。凭证和远程连接配置也应只在选中该实现时加载。

在项目根目录启动一次独立的开发实例，选择受信任、可写且不含符号链接的存储目录。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'sqlite'
$env:SQLITE_PATH = './target/sharded-demo.db'
$env:NIGHTCORD_STORAGE_TYPE = 'sharded'
$env:NIGHTCORD_STORAGE_ROOT = './target/sharded-files'
.\mvnw.cmd spring-boot:run
```

另开终端按[上传示例](../management.md#给一条评论添加附件)发评并上传一张图片，检查返回的附件 ID 和磁盘路径。`target` 是临时目录，执行 Maven 清理任务会删掉示例数据。Compose 已转发存储类型。加入示例代码后，在 `.env` 设置 `NIGHTCORD_STORAGE_TYPE=sharded`，运行 `docker compose up -d --build --wait`。容器内继续使用 `/data/files` 保存附件。

## 接入对象存储

设置 `NIGHTCORD_STORAGE_TYPE=s3` 时，[`S3StorageConfig`](../../src/main/java/io/github/aaaasssddf/nightcord/config/S3StorageConfig.java) 创建 AWS SDK for Java 2.x 的 `S3Client`，应用关闭时由 Spring 释放。[`S3AttachmentStorage`](../../src/main/java/io/github/aaaasssddf/nightcord/storage/S3AttachmentStorage.java) 通过构造器接收客户端、桶名和前缀，沿用接口默认的图片、音频和视频三类。使用方法见 [S3 部署说明](../docker.md#使用-s3-存储附件)。

| 方法 | 对象存储操作与注意事项 |
| --- | --- |
| `save` | 暂存至临时文件，核对[实际字节数](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/best-practices-s3-uploads.html)，再用 [PutObject](https://docs.aws.amazon.com/AmazonS3/latest/API/API_PutObject.html) 和 `If-None-Match: *` 独占创建。为并发上传预留临时磁盘空间。使用兼容服务前，在隔离桶中验证同一键的第二次条件写入失败且原内容不变。 |
| `open` | 用 [HeadObject](https://docs.aws.amazon.com/AmazonS3/latest/API/API_HeadObject.html) 查询长度。缺失时抛 `NoSuchFileException`，权限错误和超时按存储故障处理。返回的 `Resource` 每次开流都重新请求对象。 |
| `delete` | 用 [DeleteObject](https://docs.aws.amazon.com/AmazonS3/latest/API/API_DeleteObject.html) 按键删除，重复删除保持幂等。开启版本控制的桶可能保留历史版本，需单独管理保留期限。 |

## 远程存储与迁移

- **上传失败**。服务在 `save` 成功后才注册回滚清理，然后写入元数据。远程写入结果不明时，需核对对象与数据库记录，避免误删同键的旧对象。
- **删除失败**。主动删除时，服务先删除元数据，事务提交后再执行 `storage.delete`。回调遇到 `IOException` 只记录日志，没有自动重试。远程存储应限制请求超时，安排失败重试或定期核对孤立对象。上传期间评论行被锁定，避免无限重试。
- **下载与审核**。远程实现可先查询对象元数据，再返回延迟开流的 `Resource`。保持桶私有，前端继续请求 `/api/attachments/{id}`。管理员可预览待审内容，公开下载需通过评论及祖先的可见性检查。
- **切换已有实例**。[`AttachmentEntity`](../../src/main/java/io/github/aaaasssddf/nightcord/entity/AttachmentEntity.java) 没有存储后端字段。先停写并备份数据库与附件，按 UUID 复制到目标布局，例如从 `/data/files/<UUID>` 复制到桶内的 `attachments/<UUID>`。核对数量、大小和内容后再切换配置。保留源数据，抽查旧附件下载及审核权限，通过后再恢复写入。

## 扩展关系数据库

数据库适配沿用仓储接口。以 [`CommentReadRepository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository/CommentReadRepository.java) 和 [`CommentWriteRepository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository/CommentWriteRepository.java) 为例，两者由 [`SqlCommentRepository`](../../src/main/java/io/github/aaaasssddf/nightcord/repository/sql/SqlCommentRepository.java) 实现。部分 Mapper 直接继承仓储接口，例如 [`PageViewMapper`](../../src/main/java/io/github/aaaasssddf/nightcord/mapper/PageViewMapper.java)。

1. 在 [`pom.xml`](../../pom.xml) 加 JDBC 驱动。参照 [MySQL 配置](../../src/main/resources/application-mysql.yml) 添加 `application-<名称>.yml` 和 [建表脚本](../../src/main/resources/db)。保留显式建表开关、主外键、唯一约束及文章标识的大小写语义。
2. [`MybatisPlusConfig`](../../src/main/java/io/github/aaaasssddf/nightcord/config/MybatisPlusConfig.java) 使用 JDBC 报告的数据库产品名匹配 `databaseId`。检查 Mapper 注解和 [XML](../../src/main/resources/mapper) 中的递归查询、分页、锁、主键生成和二进制字段。`PageViewMapper.increment` 必须为新产品名增加原子递增语句，缺少匹配项时 Mapper 注册就会失败。
3. 核对 [`CommentSchemaUpgrade`](../../src/main/java/io/github/aaaasssddf/nightcord/config/CommentSchemaUpgrade.java) 和 [`IdentitySchemaUpgrade`](../../src/main/java/io/github/aaaasssddf/nightcord/config/IdentitySchemaUpgrade.java) 的数据库分支。分别在空库和已有数据的副本验证初始化与升级。切换数据库配置不会搬迁旧数据。

## 回归验证

```powershell
.\mvnw.cmd "-Dtest=AttachmentStorageAdapterTest,S3AttachmentStorageTest,AttachmentTest,AttachmentRepositoryTest" test
.\mvnw.cmd "-Dtest=DatabaseSchemaTest,PageViewDialectTest,CommentSchemaUpgradeTest,IdentitySchemaUpgradeTest" test
```

[`S3AttachmentStorageTest`](../../src/test/java/io/github/aaaasssddf/nightcord/storage/S3AttachmentStorageTest.java) 在本机模拟 S3 HTTP 接口，无需云凭证。[`AttachmentTest`](../../src/test/java/io/github/aaaasssddf/nightcord/controller/AttachmentTest.java) 含本地布局断言。上线前在隔离桶中验证条件写入、下载、Range、审核权限和删除。数据库方言测试 [`PageViewDialectTest`](../../src/test/java/io/github/aaaasssddf/nightcord/repository/PageViewDialectTest.java) 使用模拟的 JDBC 元数据，还需在目标数据库实测并发递增和事务回滚。
