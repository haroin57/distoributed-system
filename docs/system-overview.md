# 分散ジョブシステム 技術仕様とワークフロー

このドキュメントは、Java + gRPC + Redis + SQLite で構成したミニ分散ジョブシステムの全体像・ワークフロー・主要クラスの動きをまとめたものです。面接での説明や再実装の理解に使ってください。

## 全体アーキテクチャ
- Master (gRPCサーバ): ジョブ受付、Redisキュー管理、DB更新、メトリクス記録。
- Worker (gRPCクライアント): ジョブ取得、CPU負荷タスク実行、結果報告、ハートビート送信。
- Redis: `job_queue` / `processing_queue` を用いたジョブキュー、`worker:<id>` でハートビート保持。
- SQLite: `jobs` テーブルで履歴・ログ、`metrics` テーブルでメトリクスを永続化。

## gRPC API
- `SubmitJob(JobRequest) -> JobResponse`: payloadを受け取り、ジョブIDを返す。
- `FetchJob(WorkerRequest) -> JobAssignment`: ワーカーがジョブを取得（キューが空なら空レスポンス）。
- `ReportResult(JobResult) -> ReportAck`: 実行結果・ログ・タイムスタンプをMasterへ送る。
- `Heartbeat(HeartbeatRequest) -> HeartbeatAck`: ワーカーの生存報告。RedisにTTL付きで記録。

## データモデル
- `jobs` テーブル: `id, payload, status(QUEUED/RUNNING/SUCCESS/FAILURE), worker_id, enqueued_at, started_at, finished_at, log`
- `metrics` テーブル: `ts, queue_length, active_workers, avg_latency_ms`

## Redis キーとキュー運用
- `job_queue`: 新規ジョブの待機列。`LPUSH` で投入。
- `processing_queue`: `BRPOPLPUSH` で `job_queue` から移動し、処理中を保持。結果受領後に `LREM` でACK。
- `worker:<id>`: ハートビート。`SETEX` で15秒TTL。

## ジョブライフサイクル (正常系)
1. Submitterが `SubmitJob` 呼び出し。Masterは `jobs` に挿入し、`job_queue` に push。
2. Workerが `FetchJob` をポーリング。`BRPOPLPUSH` で `job_queue -> processing_queue` に移動し、DBで `RUNNING` に更新。
3. Workerが擬似重負荷 (`WorkSimulator`) を実行し、ログと開始/終了時刻を収集。
4. Workerが `ReportResult` で `SUCCESS/FAILURE`、ログ、タイムスタンプを送信。
5. MasterはDBを更新し、`processing_queue` から `LREM` してACK。メトリクススレッドがキュー長/ワーカー数/平均レイテンシを `metrics` に記録。

## 競合と再現性ネタ
- 非原子的な `RPOP` + DB更新にすると二重配布・孤児ジョブが発生しやすい。現行実装は `BRPOPLPUSH` + `processing_queue` + DB更新で防止。
- ハートビートTTL切れを検知して `processing_queue` を再投入するリーパーを追加すると、障害復旧ストーリーが作りやすい。
- 競合再現ログ: `jobs.log` と `jobs` テーブルの `worker_id, started_at, finished_at` で時系列を追跡。

## 主要クラス解説
- `Config`: 環境変数から Redis/DB/gRPC ポート等を読み込む。デフォルトはローカル実行向け。
- `JobServiceImpl`: gRPCサービス本体。Submit/Fetch/Report/Heartbeat の各メソッドでRedis + SQLiteを更新。
- `RedisQueueClient`: `job_queue`/`processing_queue` の操作、ハートビート、キュー長/ワーカー数計測。
- `JobRepository`: SQLite操作。ジョブの登録・状態更新・メトリクス挿入・平均レイテンシ計算。
- `MasterServer`: gRPCサーバ起動、メトリクス定期収集スレッドの管理。
- `WorkerClient`: ワーカー本体。Fetch→実行→Report のループとハートビート送信。
- `WorkSimulator`: CPUバウンドな疑似タスク（SHA-256計算を多数回）。開始/終了タイムスタンプとログを返す。
- `SubmitJobClient`: 1件のジョブを送る簡易クライアント（デモ用）。

## ワークフロー例（3ワーカー並列）
1. Master起動 → Redis/SQLiteに接続。
2. Worker A/B/C 起動、ハートビートを送信しながら `FetchJob` を待機。
3. Submitterが10件投入 → Redis `job_queue` に10件。
4. A/B/C が並列に `BRPOPLPUSH` でジョブ取得し、DBを `RUNNING` に更新。
5. 各ワーカーが `WorkSimulator` 実行 → `ReportResult` 送信 → Masterが DB更新 + `processing_queue` ACK。
6. メトリクススレッドが10秒ごとにキュー長/ワーカー数/平均レイテンシを記録。
7. 競合実験: `JobServiceImpl.fetchJob` を一時的に非原子化し、同じ job_id を複数ワーカーが処理 → ログで確認 → 元に戻す、という改善ストーリーを作成可能。

## 拡張アイデア
- リーパー: TTL切れワーカーの `processing_queue` アイテムを再キュー。
- メトリクス活用: CSV出力 → Pythonで負荷予測モデル → スケールアウト判断。
- 実ジョブ: NLP学習をPythonサブプロセスとして呼び出し、ログと結果を同一フローで保存。
