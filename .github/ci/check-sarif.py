"""Require complete CodeQL output and block high-severity security results."""
import json, sys
from pathlib import Path

def check(root):
    paths=sorted(Path(root).rglob("*.sarif"))
    if not paths:
        raise ValueError("No SARIF output")
    count=0
    blocked=set()
    for path in paths:
        doc=json.loads(path.read_text())
        runs=doc.get("runs")
        if not isinstance(runs,list) or not runs:
            raise ValueError("No analysis runs")
        for run in runs:
            if any(i.get("executionSuccessful") is False for i in run.get("invocations",[])):
                raise ValueError("Analysis failed")
            rules={r["id"]:r for r in run["tool"]["driver"].get("rules",[])}
            results=run.get("results")
            if not isinstance(results,list):
                raise ValueError("No result collection")
            for result in results:
                count+=1
                rule=rules.get(result.get("ruleId"))
                if rule is None: raise ValueError("Unresolved result rule")
                props=rule.get("properties",{})
                raw=props.get("security-severity")
                tags=props.get("tags",[])
                if raw is None:
                    if "security" in tags: raise ValueError("Unscored security finding")
                    continue
                score=float(raw)
                if not 0 <= score <= 10: raise ValueError("Invalid security severity")
                if score>=7: blocked.add((rule["id"],score))
    return count,sorted(blocked)
if __name__=="__main__":
    try:
        count,blockers=check(sys.argv[1])
    except (ValueError,KeyError,TypeError,OSError) as exc:
        raise SystemExit("Static scan incomplete: "+str(exc))
    for rule,score in blockers: print(f"Blocking CodeQL rule: {rule} (severity {score})")
    print(f"CodeQL returned {count} results; {len(blockers)} high-severity rule(s)")
    raise SystemExit(bool(blockers))
