#!/usr/bin/env bash
# 用法：bash scripts/gradle_with_robolectric_retry.sh ./gradlew <参数...>
#
# Robolectric 在测试运行期才从 Maven Central 下载 android-all-instrumented 运行包
# （API 33/34/36/37 各一份，几十 MB）。CDN 偶发 429/超时会让所有 Robolectric 类在
# classMethod 阶段一起报 "Failed to fetch maven artifact org.robolectric:... "，
# 与仓库代码无关。这里只对这一种失败重试：第一次已经跑完的 lint / 编译结果会被
# Gradle 判定为 up-to-date，重试基本只重跑失败的测试任务。
#
# 日志输出到 $GRADLE_RETRY_LOG（缺省用临时文件），便于 CI 后续的失败诊断步骤读取。
set -o pipefail

if [ "$#" -eq 0 ]; then
  echo "用法：$0 <命令> [参数...]" >&2
  exit 2
fi

log_file="${GRADLE_RETRY_LOG:-$(mktemp -t gradle-robolectric-retry.XXXXXX.log)}"
max_attempts="${GRADLE_RETRY_ATTEMPTS:-3}"
attempt=1

while :; do
  "$@" 2>&1 | tee "$log_file"
  status=${PIPESTATUS[0]}
  if [ "$status" -eq 0 ]; then
    break
  fi
  if grep -q 'Failed to fetch maven artifact org.robolectric:android-all-instrumented' "$log_file" \
    && [ "$attempt" -lt "$max_attempts" ]; then
    echo "::warning::Robolectric 运行包下载失败（第 ${attempt} 次，共 ${max_attempts} 次），20 秒后重试"
    attempt=$((attempt + 1))
    sleep 20
    continue
  fi
  exit "$status"
done
