# 使用 Docker 部署 Nightcord

从项目根目录执行命令。Dockerfile 使用 Maven 和 JDK 21 构建，运行阶段只复制应用 JAR，使用 Java 21 和普通用户 `nightcord`。构建上下文只包含 `pom.xml` 和 `src/main`，无需提供登录凭证。

## 使用 Compose 启动

```powershell
docker compose up -d --build --wait
docker compose ps
docker compose logs nightcord
```

默认使用 SQLite 和游客评论。[健康检查](http://127.0.0.1:8080/actuator/health)应返回 `{"status":"UP"}`。[管理页](http://127.0.0.1:8080/admin/index.html)默认用户名为 `admin`，本次启动的随机密码见日志。要固定密码，请在根目录 `.env` 中设置 `SPRING_SECURITY_USER_PASSWORD`。

若 8080 已被占用，在 `.env` 中写入 `NIGHTCORD_PORT=18080`，同步调整博客的服务地址及平台回调。默认只监听宿主机回环地址，适合本地和同机反向代理。需要绑定其他地址时可设置 `NIGHTCORD_BIND`。对外提供服务请使用 HTTPS。

## 配置社交登录

首次配置可将 [`.env.example`](../.env.example) 复制为根目录的 `.env`，已存在时直接编辑。以下为本地 Hexo 使用 GitHub 登录的例子，请将两处占位值换成实际凭证。

```dotenv
SPRING_PROFILES_ACTIVE=sqlite,github
NIGHTCORD_ALLOWED_ORIGINS=http://127.0.0.1:4000
GITHUB_CLIENT_ID=替换为客户端ID
GITHUB_CLIENT_SECRET=替换为客户端密钥
```

在 GitHub OAuth App 登记 `http://127.0.0.1:8080/login/oauth2/code/github`。白名单填**博客来源**，回调填**后端地址**。浏览器若打开 `http://localhost:4000`，白名单也要使用该来源。多个来源以逗号分隔，只填写受信任的来源。

每次选择一个数据库配置，再追加需要的登录渠道，例如 `sqlite,github,qq`。各平台的变量和回调路径见[外部登录配置](accounts.md#启用外部登录)。公网部署时，将 `NIGHTCORD_LOGIN_BASE` 和 `NIGHTCORD_PUBLIC_URL` 设为后端对外地址，例如 `https://comments.example.org`，末尾不加斜杠。QQ 互联需登记符合平台要求的公网回调。

修改 `.env` 后执行以下命令，Compose 会应用新的环境变量，无需重新构建镜像。终端已设置的同名变量优先于 `.env`。

```powershell
docker compose up -d --wait
Invoke-RestMethod http://127.0.0.1:8080/api/auth/providers
```

返回的列表只包含已启用的外部渠道，游客模式下为空。仅执行 [`docker compose restart`](https://docs.docker.com/reference/cli/docker/compose/restart/) 不会重新读取配置。

## 直接使用 docker run

也可以单独运行镜像。下面用 PowerShell 7 在终端输入 GitHub 凭证，通过 `-e 变量名` 传给容器。请确保同一宿主机端口只运行一个实例。

```powershell
docker build -t nightcord:local .
$env:GITHUB_CLIENT_ID = Read-Host 'GitHub Client ID'
$env:GITHUB_CLIENT_SECRET = Read-Host 'GitHub Client Secret' -MaskInput
docker run -d --name nightcord -p 127.0.0.1:8080:8080 `
  -v nightcord-data:/data `
  -e SPRING_PROFILES_ACTIVE=sqlite,github `
  -e NIGHTCORD_ALLOWED_ORIGINS=http://127.0.0.1:4000 `
  -e GITHUB_CLIENT_ID -e GITHUB_CLIENT_SECRET nightcord:local
Remove-Item Env:GITHUB_CLIENT_SECRET
```

也可以把上面的所有 `-e` 参数换成 [`--env-file .env`](https://docs.docker.com/reference/cli/docker/container/run/#env)。使用每行一个 `名称=值` 的纯文本，直接运行时端口由 `-p` 控制。若后续要修改环境变量，请用同一个数据卷重新创建容器。

### 保护凭证

请勿把密钥写入 Dockerfile、构建参数或博客脚本。根目录的 `.env` 已被 Git 忽略。拥有 Docker 管理权限的人可以查看容器环境变量。若希望密钥不出现在容器环境中，可将 `GITHUB_CLIENT_SECRET=实际密钥` 等配置放在仓库外的专用文件中，去掉对应的环境变量，并在镜像名前加上以下只读挂载参数。请确保容器用户能读取该文件。

```powershell
--mount "type=bind,source=$HOME/nightcord.properties,target=/app/config/application.properties,readonly"
```

## 数据与数据库

- Compose 的 `data` 卷挂载到 `/data`，包含 `nightcord.db`、SQLite 日志和 `files/` 附件目录。执行 `docker compose down` 会保留数据，添加 `-v` 会删除卷。备份前先停服务，再备份整个卷。
- 首次启动使用新卷，不会导入本地开发库。Compose 默认的项目卷和上面 `docker run` 的 `nightcord-data` 是两个独立的卷。不要让多个实例同时写入同一个 SQLite 库。
- 连接已有 MySQL 或 PostgreSQL 时，将 `sqlite` 改为 `mysql` 或 `postgres`，设置 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` 和 `ADMIN_PASSWORD`。附件仍保存在数据卷中，数据库需单独备份。Compose 只启动 Nightcord。
- 容器内的 `localhost` 指向容器本身。同一 Docker 网络可以使用数据库服务名。连接 [Docker Desktop 宿主机](https://docs.docker.com/desktop/features/networking/)上的数据库可用 `jdbc:mysql://host.docker.internal:3306/nightcord` 或 `jdbc:postgresql://host.docker.internal:5432/nightcord`。确认目标库后按照[建表和升级说明](../README.md#mysql-与-postgresql)设置 `DB_INIT_MODE`。
