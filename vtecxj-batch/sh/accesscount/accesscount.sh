#!/bin/bash

# 本ファイルが配置されているディレクトリに移動
cd `dirname $0`

# 定数読み込み
source ./settings.txt
source ./accesscount_settings.txt
# アクセスカウンタ集計クラス(java)
ACCESSCOUNT_CLASS="jp.reflexworks.batch.AccessCountApp"

# Java・pythonバージョン確認
echo '[accesscount] os version:' "$(cat /etc/os-release 2>&1)"
echo '[accesscount] java version:' "$(java -version 2>&1)"
echo '[accesscount] python3 version:' "$(python3 --version 2>&1)"
echo '[accesscount] gcloud version:' "$(gcloud --version 2>&1)"
echo '[accesscount] kubectl version:' "$(kubectl version 2>&1)"

# アクセスカウンタ集計、ストレージ容量取得
echo '[accesscount] 開始'
java -cp $CLASSPATH $JAVA_OPTIONS $ACCESSCOUNT_CLASS $GCLOUD_DIR
echo '[accesscount] 終了'
