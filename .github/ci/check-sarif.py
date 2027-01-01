"""Require complete CodeQL output and block high-severity security results."""
import json, sys, re
from pathlib import Path

def resolve(items, index, field, value):
    """Resolve a unique SARIF reference, and check its redundant identifier."""
    if not isinstance(items,list):
        raise ValueError("Invalid SARIF descriptor collection")
    if index is not None and index != -1:
        if type(index) is not int or not 0 <= index < len(items):
            raise ValueError("Invalid SARIF reference index")
        item=items[index]
        if value is not None and item.get(field)!=value:
            raise ValueError("Inconsistent SARIF descriptor reference")
        return item
    if not isinstance(value,str) or not value:
        raise ValueError("Unidentified SARIF descriptor")
    matches=[item for item in items if item.get(field)==value]
    if len(matches)!=1:
        raise ValueError("Unresolved or ambiguous SARIF descriptor")
    return matches[0]

def rule_for(tool,result):
    # SARIF 2.1.0 §§3.27.7, 3.52, 3.54: rule references can identify
    # a descriptor inside a query-pack extension instead of the driver.
    driver=tool["driver"]
    extensions=tool.get("extensions",[])
    ref=result.get("rule",{})
    component_ref=ref.get("toolComponent",{})
    index=component_ref.get("index",-1)
    guid=component_ref.get("guid")
    if index!=-1:
        component=resolve(extensions,index,"guid",guid)
    elif guid is not None:
        component=resolve([driver,*extensions],None,"guid",guid)
    else:
        component=driver
    if "name" in component_ref and component_ref["name"]!=component.get("name"):
        raise ValueError("Inconsistent SARIF component name")
    result_id=result.get("ruleId")
    ref_id=ref.get("id",result_id)
    if result_id is not None and ref_id!=result_id:
        raise ValueError("Inconsistent SARIF rule ID")
    result_index=result.get("ruleIndex",-1)
    ref_index=ref.get("index",result_index)
    if result_index!=-1 and ref_index!=result_index:
        raise ValueError("Inconsistent SARIF rule index")
    rules=component.get("rules",[])
    guid=ref.get("guid")
    if ref_index!=-1 or guid is not None:
        rule=resolve(rules,ref_index,"guid",guid)
        if ref_id is not None and rule["id"]!=ref_id:
            # The SARIF standard permits exactly one suffix for subrules.
            base,sep,_=ref_id.rpartition("/")
            if not sep or base!=rule["id"]:
                raise ValueError("Inconsistent SARIF rule descriptor ID")
    else:
        rule=resolve(rules,None,"id",ref_id)
    return rule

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
            results=run.get("results")
            if not isinstance(results,list):
                raise ValueError("No result collection")
            for result in results:
                count+=1
                try:
                    rule=rule_for(run["tool"],result)
                except ValueError as exc:
                    # Report descriptor ID, not messages or scanned source text.
                    raise ValueError(f"{exc} for rule {result.get('ruleId','<no id>')!r}") from exc
                props=rule.get("properties",{})
                raw=props.get("security-severity")
                tags=props.get("tags",[])
                if raw is None:
                    if "security" in tags: raise ValueError("Unscored security finding")
                    continue
                score=float(raw)
                if not 0 <= score <= 10: raise ValueError("Invalid security severity")
                if score>=7:
                    blocked.add((rule["id"],score))
                    if __name__=="__main__":
                        for loc in result.get("locations",[]):
                            place=loc.get("physicalLocation",{})
                            artifact=place.get("artifactLocation",{})
                            uri=artifact.get("uri")
                            if uri is None and type(artifact.get("index")) is int:
                                ix=artifact["index"]
                                artifacts=run.get("artifacts",[])
                                if 0<=ix<len(artifacts):
                                    uri=artifacts[ix].get("location",{}).get("uri")
                            line=place.get("region",{}).get("startLine")
                            if (isinstance(uri,str) and re.fullmatch(r"[A-Za-z0-9_.@/%+\-]{1,500}",uri)
                                and not uri.startswith("/") and type(line) is int and line>0):
                                print(f"Blocking CodeQL location: {rule['id']} {uri}:{line}")
    return count,sorted(blocked)
if __name__=="__main__":
    try:
        count,blockers=check(sys.argv[1])
    except (ValueError,KeyError,TypeError,AttributeError,OSError) as exc:
        raise SystemExit("Static scan incomplete: "+str(exc))
    for rule,score in blockers: print(f"Blocking CodeQL rule: {rule} (severity {score})")
    print(f"CodeQL returned {count} results; {len(blockers)} high-severity rule(s)")
    raise SystemExit(bool(blockers))
