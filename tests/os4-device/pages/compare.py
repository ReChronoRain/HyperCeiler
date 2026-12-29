"""Join the observed live preference tree to the source inventory by exact key."""
import argparse
import csv
import json
from collections import Counter, defaultdict
from pathlib import Path


def parse(path):
    pages = set()
    flags = defaultdict(list)
    issues = []
    changed = []
    expected = []
    phone = None
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        tag, *fields = line.split("\t")
        if tag == "device":
            phone = fields
        elif tag == "index":
            count, _, names = fields
            expected = names.split(",")
            if int(count) != len(expected):
                raise ValueError("Incomplete page index")
        elif tag == "page":
            name, _, *values = fields
            if name in pages:
                raise ValueError("Duplicate page " + name)
            pages.add(name)
            for value in values:
                key, flag = value.rsplit("=", 1)
                flags[key].append((name, flag))
        elif tag == "changed":
            changed.append(fields)
        elif tag not in {"ready", "complete"}:
            issues.append(line)
    if not phone or not expected or not pages:
        raise ValueError("Run the on-device test first")
    return phone, expected, pages, flags, changed, issues


def merge(source, log, out, observations=None):
    phone, expected, pages, flags, changed, issues = parse(log)
    out.mkdir(exist_ok=True, parents=True)
    labels = {"selectable": "可选择", "display": "仅展示", "disabled": "已禁用", "hidden": "已隐藏"}
    with source.open(encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))
    keys = {row["设置键"] for row in rows}
    if len(keys) != len(rows):
        raise ValueError("Input must have unique setting keys")
    observations = observations or {}
    if set(observations)-keys:
        raise ValueError("Unknown observation keys " + str(sorted(set(observations)-keys)))
    counts = Counter()
    for row in rows:
        key = row["设置键"]
        entries = flags.get(key, [])
        states = {flag for _, flag in entries}
        best = next((v for k, v in labels.items() if k in states), "当前路由未找到")
        row["真机控件状态"] = best
        row["真机页面与逐页状态"] = " | ".join(p + " " + labels[v] for p, v in entries)
        row["功能实测或复核记录"] = observations.get(key, "待验证实际效果")
        counts[best] += 1
    with (out/"settings-device.csv").open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    info = dict(device=phone, source_keys=len(keys), pages=len(pages), missing_pages=sorted(set(expected)-pages),
                ui_states=counts, audit_issues=issues, page_side_effects=Counter(reason for _,reason in changed),
                unlisted_runtime_keys=sorted(set(flags)-keys))
    (out/"device-summary.json").write_text(json.dumps(info,ensure_ascii=False,indent=2),encoding="utf8")
    print(phone,len(pages),counts,"issues",len(issues))
    return info


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("settings",type=Path)
    parser.add_argument("log",type=Path)
    parser.add_argument("out",type=Path)
    parser.add_argument("--observations",type=Path,help="JSON map of exact keys to evidence for this device")
    args=parser.parse_args()
    evidence=json.loads(args.observations.read_text(encoding="utf-8-sig")) if args.observations else {}
    result=merge(args.settings,args.log,args.out,evidence)
    if result["audit_issues"] or result["missing_pages"]:
        raise SystemExit("Incomplete run. Consult device-summary.json")
