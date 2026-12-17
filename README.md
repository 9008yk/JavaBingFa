# Java 高并发库存扣减示例

这是一个用于学习 Java 高并发的迷你项目，包含两个可对比的版本：

| 模式 | 接口前缀 | 状态存储 | 并发控制 | 适用范围 |
| --- | --- | --- | --- | --- |
| 单机版 | `/api/single` | JVM 内存 | 全局 `ReentrantLock` | 单个应用进程，用来观察锁竞争 |
| 分布式版 | `/api/distributed` | Redis | Redis Lua 原子脚本 | 多个应用实例共享库存 |

## 环境

- Java 21
- Maven 3.9+
- Redis，默认连接 `localhost:6380`
- 可选：Docker Desktop

项目默认使用 `6380` 端口，避免和常见的本地 `6379` Redis 冲突。Redis 地址可通过环境变量覆盖：

```powershell
$env:REDIS_HOST = "localhost"
$env:REDIS_PORT = "6380"
```

使用 Docker 启动 Redis：

```powershell
docker compose up -d
```

也可以直接使用本机 Redis：

```powershell
redis-server --port 6380 --appendonly no
```

## 启动应用

在 `C:\Users\Yang\Desktop\JavaBingFa` 执行：

```powershell
mvn spring-boot:run
```

应用默认监听 `http://localhost:8080`。单机版不访问 Redis；分布式版需要先启动 Redis。

## 接口说明

初始化库存：

```powershell
Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/single/products/demo/stock?stock=100"
```

查询库存：

```powershell
Invoke-RestMethod "http://localhost:8080/api/single/products/demo/stock"
```

下单扣减：

```powershell
$body = @{
    requestId = "request-001"
    productId = "demo"
    userId = "user-001"
    quantity = 1
} | ConvertTo-Json

Invoke-WebRequest -Method Post `
  -Uri "http://localhost:8080/api/single/orders" `
  -ContentType "application/json" `
  -Body $body `
  -SkipHttpErrorCheck
```

查询幂等请求对应的订单：

```powershell
Invoke-RestMethod `
  "http://localhost:8080/api/single/orders/demo/request-001"
```

把 URL 中的 `single` 换成 `distributed`，即可调用分布式版：

```powershell
Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/distributed/products/demo/stock?stock=100"
```

返回状态：

- `201` + `ACCEPTED`：扣减成功
- `200` + `DUPLICATE`：相同 `(productId, requestId)` 重试，返回原订单，不重复扣库存
- `409` + `SOLD_OUT`：库存不足
- `409`：重复使用 `requestId` 但请求内容不同，或重复初始化库存
- `400`：参数非法
- `404`：商品或订单不存在

`productId` 和 `requestId` 只允许 `[A-Za-z0-9_-]`，长度 1 到 64。库存一旦初始化，不提供重置接口，避免误删幂等记录；需要重新演示时使用新的 `productId`。

## 单机版压测

确保应用运行在 `8080`：

```powershell
pwsh ./scripts/stress-test.ps1 `
  -Mode single `
  -BaseUrls "http://localhost:8080" `
  -Stock 100 `
  -Requests 500 `
  -Concurrency 50
```

期望结果：`ACCEPTED=100`、`SOLD_OUT=400`、最终库存为 `0`。

## 分布式版多实例验证

先启动 Redis，然后打开两个终端，在同一项目目录分别启动两个实例。

终端 1：

```powershell
$env:SERVER_PORT = "8081"
mvn spring-boot:run
```

终端 2：

```powershell
$env:SERVER_PORT = "8082"
mvn spring-boot:run
```

第三个终端执行压测，请求会轮流发送到两个实例：

```powershell
pwsh ./scripts/stress-test.ps1 `
  -Mode distributed `
  -BaseUrls "http://localhost:8081,http://localhost:8082" `
  -Stock 100 `
  -Requests 500 `
  -Concurrency 50
```

期望结果仍然是 `ACCEPTED=100`、`SOLD_OUT=400`、最终库存为 `0`。这证明两个进程使用同一份 Redis 库存，没有各自扣减。

## 自动化测试

普通测试会运行单机并发测试，Redis 测试默认跳过：

```powershell
mvn test
```

先启动 `6380` 端口的 Redis，再启用分布式测试：

```powershell
$env:RUN_REDIS_TESTS = "true"
$env:REDIS_TEST_PORT = "6380"
mvn test
```

分布式测试会验证：

- 200 个并发请求竞争 50 件库存，只成功 50 个
- 20 个相同 `requestId` 并发请求只扣减一次

## 关键实现

单机版：

- 使用一个全局 `ReentrantLock` 同时保护库存表和订单幂等表。
- 代码简单且单进程内正确，但所有请求串行，适合作为后续优化的对照基线。
- 状态只在内存里，应用重启后丢失，无法跨多个实例共享。

分布式版：

- Redis Lua 脚本把“查幂等记录、校验库存、扣减库存、写订单”放在一次原子执行中。
- 所有应用实例调用同一段脚本，因此不会出现两个实例同时把最后一件库存卖出去。
- Key 使用 `seckill:{productId}:...` 形式，同一商品的库存和订单位于同一 Redis Cluster hash slot。
- `requestId` 的幂等作用域是 `(productId, requestId)`，因此同一个商品内重试是安全的。
- 订单记录目前不设置过期时间，避免幂等记录过期后重复扣减；生产环境需要按业务窗口设计清理或归档策略。

## 当前边界

这是学习并发控制的简化实现，不是完整生产秒杀系统：

- 没有 MySQL 持久化、消息队列、异步落单、补偿和对账。
- 没有网关限流、防刷、超时、熔断和降级。
- Redis 是库存来源和单点依赖，生产环境需要高可用、持久化和容量治理。
- 后续可在现有接口上继续扩展数据库订单、MQ 异步削峰、唯一索引幂等、限流和库存分片。
