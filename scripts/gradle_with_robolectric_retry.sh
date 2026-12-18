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
# Maven Central 的 429 往往持续几分钟：光是快速重试三次仍会全灭，所以给 6 次机会并逐次退避。
max_attempts="${GRADLE_RETRY_ATTEMPTS:-6}"
attempt=1

# Gradle 失败时只打印「There were failing tests」，具体用例名要到 XML 里才有。
# CI 日志是唯一能回看的现场，所以这里在退出前把失败用例逐条打出来。
print_failing_cases() {
  report_dir="${GRADLE_TEST_REPORT_DIR:-app/build/test-results/testDebugUnitTest}"
  [ -d "$report_dir" ] || return 0
  python_bin=""
  if command -v python3 >/dev/null 2>&1; then
    python_bin=python3
  elif command -v python >/dev/null 2>&1; then
    python_bin=python
  fi
  if [ -z "$python_bin" ]; then
    # 没有 Python 时退回 grep：至少能指出是哪几个测试类挂了。
    grep -l -e '<failure' -e '<error' "$report_dir"/*.xml 2>/dev/null || echo "（无 Python，且未找到失败用例 XML）"
    return 0
  fi
  "$python_bin" - "$report_dir" <<'PY' || true
import glob
import sys
import xml.etree.ElementTree as ET

report_dir = sys.argv[1]
printed = False
for path in sorted(glob.glob(report_dir + "/*.xml")):
    try:
        root = ET.parse(path).getroot()
    except Exception:
        continue
    for case in root.iter("testcase"):
        bad = [child for child in case if child.tag in ("failure", "error")]
        if not bad:
            continue
        message = (bad[0].get("message") or bad[0].text or "").strip()
        first_line = message.splitlines()[0] if message else "(no message)"
        print("FAILED %s.%s :: %s" % (case.get("classname"), case.get("name"), first_line))
        printed = True
if not printed:
    print("（未找到失败用例 XML，可能是编译期失败）")
PY
}

while :; do
  "$@" 2>&1 | tee "$log_file"
  status=${PIPESTATUS[0]}
  if [ "$status" -eq 0 ]; then
    break
  fi
  # Gradle 的控制台输出会按列宽折行，`Failed to fetch maven artifact org.robolectric:...`
  # 可能被拆成两行，所以别匹配整句，只要求两个片段各自出现。
  if grep -q 'android-all-instrumented' "$log_file" \
    && grep -q 'Failed to fetch' "$log_file" \
    && [ "$attempt" -lt "$max_attempts" ]; then
    case "$attempt" in
      1) delay=15 ;;
      2) delay=30 ;;
      3) delay=60 ;;
      4) delay=90 ;;
      *) delay=120 ;;
    esac
    echo "::warning::Robolectric 运行包下载失败（第 ${attempt} 次，共 ${max_attempts} 次），${delay} 秒后重试"
    attempt=$((attempt + 1))
    sleep "$delay"
    continue
  fi
  echo "::group::Failed test cases"
  print_failing_cases
  echo "::endgroup::"
  exit "$status"
done
