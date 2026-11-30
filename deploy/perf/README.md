# 商品列表压测（公网）

`items.jmx` 是一份自包含的 JMeter 计划：打开、点启动即可对线上商品列表发起固定并发压测。参数全部写死在文件里，不需要粘贴 Token，也不依赖环境变量。

被压接口：

```http
GET https://xixixi.site/api/v1/items?page=0&size=20
Authorization: Bearer <登录返回的 accessToken>
```

## 运行

1. 用 JMeter 5.6.3（Java 17+）打开 `deploy/perf/items.jmx`。
2. 点击绿色启动按钮。
3. 等计划跑完（约 4.5 分钟），看「聚合报告」里 `商品列表` 那一行。

计划开头是一个 `setUp` 线程组「登录取 Token」：用固定账号调 `POST /api/v1/auth/login`，取出 `accessToken` 交给主线程组。登录失败（非 200 或取不到 Token）会立刻终止整个测试并在日志里写明原因，不会白跑一分钟全是 401。

## 计划结构

| 节点 | 作用 |
|---|---|
| `登录取 Token`（setUp 线程组，1 次） | 登录、断言 200、提取 `$.accessToken`、失败终止 |
| `商品列表用户`（主线程组） | 100 个虚拟用户，30 秒起量，持续 240 秒，循环直到时间到 |
| `聚合报告` | GUI 里直接看样本数、P90/P95/P99、吞吐量、异常率 |
| `明细数据（自动落盘 jtl）` | 每次运行写一份 `results/items-<时间>.jtl`，用于失败归因 |
| `查看结果树` | 默认禁用，排查单次请求时再打开 |

## 硬编码参数

| 参数 | 值 | 位置 |
|---|---|---|
| 协议 / 域名 / 端口 | `https` / `xixixi.site` / `443` | 两个取样器的 `domain`、`port`、`protocol` |
| 查询参数 | `page=0`、`size=20` | 「商品列表」取样器 |
| 并发用户数 | `100` | 线程组的 `num_threads` |
| 起量时间 | `30` 秒 | 线程组的 `ramp_time` |
| 压测时长 | `240` 秒 | 线程组的 `duration` |
| 连接 / 响应超时 | `3000` / `5000` 毫秒 | 两个取样器 |
| 断言 | HTTP 200 且响应含 `$.items` | 「商品列表」子节点 |

改负载只改主线程组三个数字：线程数、ramp-up、持续时长。想对比多个档位就复制几份计划、改数字后分别跑。

## 账号

登录账号写在「登录」取样器的请求体里：

```json
{"username":"perf_probe","password":"PerfLoad123"}
```

`perf_probe` 是线上单独注册的压测专用学生账号，只用于读接口，与他人数据无关。不要把这个位置换成真实用户的密码；如需更换账号，保持同一格式改这一行即可。

请求头里的 `Bearer ${__P(token)}` 是登录结果在主线程组与 setUp 线程组之间的内部传递，不是可配置项，也不需要改动。

## 结果判读

「聚合报告」只看 `商品列表` 一行；`登录` 只有 1 个样本，会拉高整体平均值，不要混着看。

| 列 | 含义 |
|---|---|
| `# Samples` | 请求总数 |
| `Average` / `Median` | 平均 / 中位响应时间 |
| `90% / 95% / 99%` | 百分位响应时间 |
| `Min / Max` | 最小 / 最大响应时间（含最慢请求） |
| `Error %` | 失败比例，期望为 0 |
| `Throughput` | 实际吞吐（请求/秒），由响应时间决定，不是目标值 |

这是普通线程组闭环模型：每个用户收到响应后立即发下一个请求，没有思考时间。线程数控制并发用户，不是目标 QPS；响应变慢时请求速率随之下降。它适合观察“并发升高时延迟和吞吐怎么变”，不能证明系统能承受某个独立的外部到达速率。

## 失败归因

每次运行结束会在 `deploy/perf/results/` 下留一份 `items-<时间>.jtl`（已被 gitignore）。按 `responseCode` 和 `responseMessage` 汇总：

```bash
python3 deploy/perf/report.py deploy/perf/results/items-20261130-142449.jtl
```

输出形如：

```text
样本 171952，成功 171952，失败 0（0.00%）
耗时 P50 106ms / P95 243ms

== 按 responseCode ==
  171952 100.00%  P95=243ms  200

== 失败明细（responseCode + responseMessage + 断言消息）==
    1538 8.07%  Non HTTP response code: java.net.SocketTimeoutException | Read timed out | Test failed
```

`Non HTTP response code` 开头的条目是客户端侧失败（超时、连接被拒），对应的 HTTP 状态码并不存在；真正的 5xx 才会显示成 `500` / `502` / `503`。这两类要分开看：前者多半是排队太久或被压机自身受限，后者才是服务端出错。

落盘文件名是绝对路径，仓库位置变了需要改 `items.jmx` 里「明细数据」监听器的 `filename`。

## 边界

- 只测一个只读接口、固定 `page=0 size=20` 的热首页，不覆盖写操作、订单和事务。
- 单账号单 Token，无法反映多用户、多角色下的表现。
- 请求耗时包含公网链路和 TLS，低并发下测到的更多是网络往返。
- 只有客户端采样，不采集服务端 CPU、GC、连接池和锁等待，无法定位瓶颈层级。
- 不能把这里的一次结果当作系统容量上界。

## 命令行运行（可选）

不想开 GUI 时：

```bash
jmeter -n -t deploy/perf/items.jmx -l /tmp/items.jtl
```

跑完可用 `jmeter -g /tmp/items.jtl -o /tmp/items-report` 生成 HTML 报告（目标目录必须不存在）。
