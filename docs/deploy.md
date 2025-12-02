# デプロイ手順 (Ubuntu サーバ想定)

このドキュメントは、単一のUbuntuサーバ上に Master/Worker/Submitter をデプロイ・実行する手順をまとめたものです。コンテナ化やsystemdサービス化の最小例も含みます。

## 前提
- Ubuntu 22.04 などのLinuxサーバ
- Java 17+
- Redis サーバ（ローカルで常駐させる想定）
- SQLiteはJDBC経由で自動生成されるため追加インストール不要
- ネットワーク: gRPCポート（デフォルト50051）が開いていること

## 1. 必要パッケージのインストール
```bash
sudo apt-get update
sudo apt-get install -y openjdk-17-jdk redis-server
# Gradleをまだ入れていなければ:
sudo apt-get install -y gradle
# Redisを有効化・起動
sudo systemctl enable redis-server
sudo systemctl start redis-server
```

## 2. ソース配置
リポジトリをサーバ上に配置（例: `/opt/distributed-system`）。本プロジェクトは `build.gradle` があるディレクトリで操作する。

## 3. ビルド
```bash
cd /opt/distributed-system
gradle build
```
※ネットワーク制約がある場合は、依存取得済みのマシンで `~/.gradle` を持ち込むなど工夫してください。

## 4. 実行に使う主な環境変数
- `GRPC_PORT` (デフォルト 50051): Masterのlistenポート
- `MASTER_HOST` / `MASTER_PORT`: Worker/Submitterが接続する先（同一マシンなら `localhost`/`50051`）
- `REDIS_HOST` / `REDIS_PORT`: Redis接続先（デフォルト `localhost`/`6379`）
- `DB_PATH`: SQLiteファイルパス（デフォルト `data/jobs.db`、自動生成）
- `FETCH_TIMEOUT_SECONDS`: Workerのブロッキング取得タイムアウト（デフォルト5秒）
- `METRICS_INTERVAL_SECONDS`: メトリクス収集間隔（デフォルト10秒）

## 5. 起動手順（手動での最小例）
### Master
```bash
cd /opt/distributed-system
GRPC_PORT=50051 REDIS_HOST=localhost DB_PATH=/opt/distributed-system/data/jobs.db \
  gradle runMaster
```
### Worker（複数プロセスを推奨）
```bash
cd /opt/distributed-system
MASTER_HOST=localhost MASTER_PORT=50051 REDIS_HOST=localhost \
  gradle runWorker
```
### Submitter（デモ用ジョブ投入）
```bash
cd /opt/distributed-system
MASTER_HOST=localhost MASTER_PORT=50051 \
  gradle runSubmit -Ppayload="demo payload"
```

## 6. systemd サービス例
ログローテーションや再起動をOSに任せたい場合の簡易ユニット例です。実際のパスに合わせてください。

`/etc/systemd/system/distributed-master.service`
```
[Unit]
Description=Distributed Job Master
After=network.target redis-server.service

[Service]
WorkingDirectory=/opt/distributed-system
Environment=GRPC_PORT=50051
Environment=REDIS_HOST=localhost
Environment=DB_PATH=/opt/distributed-system/data/jobs.db
ExecStart=/usr/bin/gradle runMaster
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
```

`/etc/systemd/system/distributed-worker@.service`
```
[Unit]
Description=Distributed Worker %i
After=network.target redis-server.service distributed-master.service

[Service]
WorkingDirectory=/opt/distributed-system
Environment=MASTER_HOST=localhost
Environment=MASTER_PORT=50051
Environment=REDIS_HOST=localhost
ExecStart=/usr/bin/gradle runWorker
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
```
有効化・起動例:
```bash
sudo systemctl daemon-reload
sudo systemctl enable distributed-master
sudo systemctl start distributed-master
sudo systemctl enable distributed-worker@1 distributed-worker@2
sudo systemctl start distributed-worker@1 distributed-worker@2
```

## 7. ヘルスチェックと運用メモ
- Redis稼働確認: `redis-cli PING` → `PONG`
- gRPCリッスン確認: `ss -ltnp | grep 50051`
- DBファイル確認: `ls -l /opt/distributed-system/data/jobs.db`
- ログ: `journalctl -u distributed-master -f` / `journalctl -u distributed-worker@1 -f`
- 競合デモを行う場合は、`JobServiceImpl.fetchJob` を非原子化するパッチを当ててからワーカー多重起動し、処理重複を観察。終わったら元に戻して本番運用に戻す。

## 8. コンテナ化のヒント（任意）
- Master/Worker を別コンテナに分け、同一Redisと同一DB（共有ボリューム）を参照させる。
- `DB_PATH` をホストマウントにして耐久性を確保。
- Workerはレプリカ数を変えるだけでスケールアウト可能。メトリクスをPrometheus等にエクスポートすると自動スケール判断に使いやすい。
