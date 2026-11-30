#!/usr/bin/env bash
set -euo pipefail
PERF_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
mkdir -p "$PERF_DIR/results"
if [[ "${1:-}" == "--gui" ]]; then
  exec jmeter -t "$PERF_DIR/dynamic.jmx" -j "$PERF_DIR/results/dynamic-gui.log"
fi
TAG="${1:-run}"
if [[ ! "$TAG" =~ ^[a-zA-Z0-9][a-zA-Z0-9._-]*$ ]]; then
  echo '测试名称只能包含字母、数字、点、下划线或短横线。' >&2
  exit 2
fi
OUT="$PERF_DIR/results/$TAG-$(date +%Y%m%d-%H%M%S)-$$"
mkdir -p "$OUT"
python3 - "$PERF_DIR/dynamic.jmx" "$OUT" "$TAG" "${2:-}" <<'PY'
import json,sys,xml.etree.ElementTree as ET
from datetime import datetime
from pathlib import Path
plan,out,tag=Path(sys.argv[1]),Path(sys.argv[2]),sys.argv[3]
root=ET.parse(plan).getroot()
group=root.find('.//ThreadGroup')
profile={key:group.findtext("*[@name='ThreadGroup."+key+"']") for key in ('num_threads','ramp_time','duration')}
profile['loops']=group.findtext("elementProp/*[@name='LoopController.loops']")
profile['on_sample_error']=group.findtext("*[@name='ThreadGroup.on_sample_error']")
request=next(node for node in root.iter('HTTPSamplerProxy') if node.get('testname')=='商品列表')
for key in ('protocol','domain','port','path','method','connect_timeout','response_timeout','use_keepalive'):
    profile[key]=request.findtext("*[@name='HTTPSampler."+key+"']")
profile['parameters']={arg.findtext("*[@name='Argument.name']"):arg.findtext("*[@name='Argument.value']") for arg in request.findall("elementProp/collectionProp/elementProp")}
profile['label']=tag
profile['note']=sys.argv[4]
profile['report_bucket_ms']=5000
profile['started_at']=datetime.now().astimezone().isoformat()
(out/'profile.json').write_text(json.dumps(profile,ensure_ascii=False,indent=2)+'\n')
PY
printf '本次结果：%s\n' "$OUT"
jmeter -n -t "$PERF_DIR/dynamic.jmx" -Jgui_results= \
  -Jjmeter.save.saveservice.output_format=csv \
  -Jjmeter.save.saveservice.timestamp_format=ms \
  -Jjmeter.save.saveservice.print_field_names=true \
  '-Jjmeter.reportgenerator.sample_filter=^商品列表$' \
  -Jjmeter.reportgenerator.overall_granularity=5000 \
  -j "$OUT/jmeter.log" -l "$OUT/requests.jtl" -e -o "$OUT/report"
printf '\n可视化报告：%s/report/index.html\n' "$OUT"
