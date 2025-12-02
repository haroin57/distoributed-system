# 分散ジョブシステム (Java + gRPC + Redis + SQLite)

Java + gRPC + Redis + SQLite で構成した小さな分散ジョブ実行システムです。Master が gRPC でジョブを受け付けて Redis キューに投入し、Worker が取り出して処理します。履歴とメトリクスは SQLite に永続化します。

## 概要
- Master: gRPC サーバ。ジョブ登録、Redis へのキュー投入、原子的な割り当て、SQLite 更新、メトリクス記録。
- Worker: ジョブ取得、CPU 負荷タスク実行、結果報告、ハートビート送信。
- Redis: `job_queue` / `processing_queue` によるジョブキューと `worker:<id>` のハートビートを管理。
- SQLite: `jobs` テーブルでジョブ履歴、`metrics` テーブルでメトリクスを保持。

## 前提
- Java 17+
- Gradle 8+（protobuf / gRPC プラグインを使用）
- Redis がローカルで稼働していること（例: `docker run -p 6379:6379 redis`）

## すぐに試す
```bash
# Redis を起動
docker run -p 6379:6379 redis

# Master を起動（デフォルト: 50051）
gradle runMaster

# 別ターミナルで Worker を複数起動
gradle runWorker
gradle runWorker

# ジョブを投入
gradle runSubmit -Ppayload="demo payload"

# （オプション）フロントエンドを起動
cd ui
npm install   # 初回のみ
npm run dev   # http://localhost:5173 で開く
```

## HTTP API と Web UI
- REST API は Master プロセス内で `API_PORT`（デフォルト 8080）で待ち受け。CORS は開放。
- エンドポイント:
  - `GET /api/overview` — キュー長、稼働ワーカー数、平均レイテンシ
  - `GET /api/jobs?limit=50` — 直近ジョブ一覧
  - `POST /api/jobs { payload }` — ジョブ投入
- Web UI（React + Vite + TypeScript）は `ui/` にあり、上記 API を呼び出してダッシュボード表示とジョブ投入を行う。`VITE_API_BASE_URL` で API のベースURLを上書き可能（例: `http://localhost:8080/api`）。

## gRPC API
`src/main/proto/jobservice.proto` に定義。
```
SubmitJob(payload) -> job_id
FetchJob(worker_id) -> job_id + payload（ジョブが無いときは空レスポンス）
ReportResult(job_id, worker_id, status, log, started_at_ms, finished_at_ms)
Heartbeat(worker_id, ts_ms)
```

## 環境変数（`Config` のデフォルトあり）
- `GRPC_PORT` (Master のリッスンポート, デフォルト 50051)
- `MASTER_HOST` / `MASTER_PORT` (Worker/Client が接続する先, デフォルト localhost/50051)
- `REDIS_HOST` / `REDIS_PORT` (デフォルト localhost/6379)
- `DB_PATH` (`data/jobs.db`)
- `FETCH_TIMEOUT_SECONDS` (Worker のブロッキング pop タイムアウト, デフォルト 5 秒)
- `METRICS_INTERVAL_SECONDS` (メトリクス記録間隔, デフォルト 10 秒)

## テーブル構造（自動生成）
```sql
jobs(id, payload, status, worker_id, enqueued_at, started_at, finished_at, log)
metrics(ts, queue_length, active_workers, avg_latency_ms)
```

## 競合や異常系の確認
- Worker を 3〜5 本並行で動かし、10 件以上のジョブを投入すると負荷状態を再現しやすい。
- 二重割り当てを発生させたい場合は、`JobServiceImpl.fetchJob` を一時的に非原子（例: `RPOP` + DB 更新、`processing_queue` 未使用）に変更すると同じ `job_id` が複数 Worker に配られたり RUNNING で停滞する。現在の `BRPOPLPUSH` + `processing_queue` + DB 更新に戻すと解消される。
- ハートビートキー `worker:<id>` は 15 秒で expire。Worker を停止させ、`processing_queue` から手動で戻すことで復旧パターンを確認できる。

## スケールとメトリクス活用
- `metrics` テーブルに `queue_length`, `active_workers`, `avg_latency_ms` を記録。CSV 出力して Python などで簡易回帰を試すことで、次の時間窓で必要な Worker 数を推定する例を作れる。
- メトリクスを閾値化し、Worker コンテナ数の増減ルールを設計する際のベースとして利用可能。

## 主なファイル
- `build.gradle` / `settings.gradle` — ビルドと gRPC/protobuf 生成
- `src/main/proto/jobservice.proto` — API 契約
- `src/main/java/com/example/distributedsystem/MasterServer.java` — gRPC サーバ + メトリクス収集
- `src/main/java/com/example/distributedsystem/WorkerClient.java` — Worker ループ + ハートビート
- `src/main/java/com/example/distributedsystem/SubmitJobClient.java` — ジョブ投入クライアント
- `src/main/java/com/example/distributedsystem/JobServiceImpl.java` — RPC 実装
- `src/main/java/com/example/distributedsystem/JobRepository.java` — SQLite 永続化
- `src/main/java/com/example/distributedsystem/RedisQueueClient.java` — Redis キュー/ハートビート
- `src/main/java/com/example/distributedsystem/WorkSimulator.java` — CPU 負荷ワークロード

## 今後の拡張例
- リーパー: ハートビート切れを検知し `processing_queue` の滞留ジョブを `job_queue` に戻す。
– 擬似タスクを NLP 学習サブプロセスに置き換え、実ジョブに近づける。
- Worker をコンテナ化し、`metrics` に基づく簡易スケーラを追加する。
