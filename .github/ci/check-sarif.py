"""Require complete CodeQL output; block high security severity or effective error level."""
import json
import math
import re
import sys
from pathlib import Path

def require(value, message):
    if not value:
        raise ValueError(message)


def resolve(items, index, field, value):
    """Find one descriptor by explicit index or an unambiguous identifier."""
    require(isinstance(items,list), "invalid SARIF descriptor list")
    if index is not None:
        require(type(index) is int and 0 <= index < len(items), "invalid SARIF reference index")
        item=items[index]
        require(value is None or item.get(field)==value, "inconsistent SARIF reference")
        return item
    require(isinstance(value,str) and bool(value), "missing SARIF descriptor identifier")
    matches=[item for item in items if item.get(field)==value]
    require(len(matches)==1, "unknown or ambiguous SARIF reference")
    return matches[0]


def index_value(value):
    require(type(value) is int and value >= -1, "invalid SARIF reference index")
    return None if value == -1 else value


def rule_for(tool,result,collection='rules'):
    # SARIF 2.1.0 §§3.27.7, 3.52 and 3.54: default to the driver unless
    # an explicit toolComponent index/GUID identifies a query-pack extension.
    driver=tool["driver"]
    extensions=tool.get("extensions",[])
    ref=result.get("rule",{})
    component_ref=ref.get("toolComponent",{})
    component_index=index_value(component_ref.get("index",-1))
    component_guid=component_ref.get("guid")
    if component_index is not None:
        component=resolve(extensions,component_index,"guid",component_guid)
    elif component_guid is not None:
        component=resolve([driver,*extensions],None,"guid",component_guid)
    else:
        component=driver
    require("name" not in component_ref or component_ref["name"]==component.get("name"),
            "inconsistent SARIF component name")
    result_id=result.get("ruleId")
    ref_id=ref.get("id",result_id)
    require(result_id is None or result_id==ref_id, "inconsistent SARIF rule ID")
    result_index=index_value(result.get("ruleIndex",-1))
    ref_index=index_value(ref.get("index",result.get("ruleIndex",-1)))
    require(result_index is None or result_index==ref_index, "inconsistent SARIF rule index")
    guid=ref.get("guid")
    rules=component.get(collection,[])
    if ref_index is not None or guid is not None:
        rule=resolve(rules,ref_index,"guid",guid)
        if ref_id is not None and rule["id"]!=ref_id:
            require(isinstance(ref_id,str) and ref_id.rpartition("/")[0]==rule["id"],
                    "inconsistent SARIF rule descriptor ID")
    else:
        rule=resolve(rules,None,"id",ref_id)
    return rule


def severity_for(rule):
    props=rule.get("properties",{})
    if "security-severity" not in props:
        return None
    raw=props["security-severity"]
    require(not isinstance(raw,bool), "invalid severity")
    severity=float(raw)
    require(math.isfinite(severity) and 0 <= severity <= 10, "invalid severity")
    return severity


def checked_level(level):
    require(isinstance(level,str) and level in {"none","note","warning","error"},
            "invalid SARIF level")
    return level


def effective_level(run, result, rule):
    """SARIF 2.1.0 §3.27.10: explicit, invocation override, descriptor default, warning."""
    kind=result.get("kind","fail")
    require(isinstance(kind,str) and kind in {"fail","pass","open","informational","notApplicable","review"},
            "invalid SARIF result kind")
    if "level" in result:
        level=checked_level(result["level"])
        # Incorrect kind/level combinations are malformed; never let an error
        # masquerade as a successful or inapplicable result.
        require((kind=="fail" and level!="none") or (kind!="fail" and level=="none"),
                "inconsistent SARIF result kind and level")
        return level
    if kind!="fail":
        return "none"
    # A provenance index explicitly ties this result to its invocation.
    invocation_index=index_value(result.get("provenance",{}).get("invocationIndex",-1))
    if invocation_index is not None:
        invocations=run.get("invocations",[])
        require(isinstance(invocations,list) and invocation_index<len(invocations),
                "invalid SARIF invocation index")
        inv=invocations[invocation_index]
        overrides=inv.get("ruleConfigurationOverrides",[])
        require(isinstance(overrides,list),"invalid SARIF configuration overrides")
        matched=[]
        for override in overrides:
            target=rule_for(run["tool"],{"rule":override["descriptor"]})
            config=override["configuration"]
            require(isinstance(config,dict),"invalid SARIF rule configuration")
            if "level" in config:
                checked_level(config["level"])
            if target is rule:
                matched.append(config)
        require(len(matched)<=1,"ambiguous SARIF configuration override")
        if matched and "level" in matched[0]:
            level=checked_level(matched[0]["level"])
            require(level!="none","invalid failing-result override level")
            return level
    default=rule.get("defaultConfiguration",{})
    require(isinstance(default,dict),"invalid SARIF default configuration")
    level=checked_level(default.get("level","warning"))
    require(level!="none","invalid failing-result default level")
    return level


def unique_object(pairs):
    """Do not permit a later duplicate JSON key to conceal earlier results."""
    result={}
    for key,value in pairs:
        require(key not in result,"Duplicate SARIF object key")
        result[key]=value
    return result


def reject_constant(_):
    raise ValueError("Invalid SARIF JSON numeric constant")


def notification_level(run, inv, notification):
    # SARIF 2.1.0 §§3.58.6, 3.27.10: explicit level, then containing
    # invocation's matching notification override, then descriptor default.
    require(isinstance(notification,dict),"Invalid SARIF notification")
    if "level" in notification:
        return checked_level(notification["level"])
    if "descriptor" not in notification:
        # No descriptor means the standard warning default; overrides cannot
        # identify this notification. Reject an ambiguous override instead.
        require(not inv.get("notificationConfigurationOverrides",[]),
                "Unresolved SARIF notification configuration")
        return "warning"
    target=rule_for(run["tool"],{"rule":notification["descriptor"]},"notifications")
    overrides=inv.get("notificationConfigurationOverrides",[])
    require(isinstance(overrides,list),"Invalid SARIF notification overrides")
    matches=[]
    for override in overrides:
        desc=rule_for(run["tool"],{"rule":override["descriptor"]},"notifications")
        config=override["configuration"]
        require(isinstance(config,dict),"Invalid SARIF notification configuration")
        if "level" in config:
            checked_level(config["level"])
        if desc is target:
            matches.append(config)
    require(len(matches)<=1,"Ambiguous SARIF notification override")
    if matches and "level" in matches[0]:
        return checked_level(matches[0]["level"])
    default=target.get("defaultConfiguration",{})
    require(isinstance(default,dict),"Invalid SARIF notification default")
    return checked_level(default.get("level","warning"))


def check(root):
    paths=sorted(Path(root).rglob("*.sarif"))
    require(bool(paths),"No SARIF output")
    count=0
    blocked=set()
    for path in paths:
        doc=json.loads(path.read_text(encoding="utf-8"),object_pairs_hook=unique_object,parse_constant=reject_constant)
        require(doc.get("version")=="2.1.0","Invalid SARIF version")
        runs=doc.get("runs")
        require(isinstance(runs,list) and bool(runs),"No analysis runs")
        for run in runs:
            tool=run["tool"]
            require(tool["driver"]["name"]=="CodeQL","Unexpected analysis tool")
            descriptors=[rule for component in [tool["driver"],*tool.get("extensions",[])]
                         for rule in component.get("rules",[])]
            scores=[severity_for(rule) for rule in descriptors]
            require(any(score is not None for score in scores),"Missing security rule metadata")
            invocations=run.get("invocations",[])
            require(isinstance(invocations,list),"Invalid SARIF invocations")
            for inv in invocations:
                require(isinstance(inv,dict) and inv.get("executionSuccessful") is True,
                        "Analysis failed or missing boolean success")
                for field in ("toolExecutionNotifications","toolConfigurationNotifications"):
                    notifications=inv.get(field,[])
                    require(isinstance(notifications,list),"Invalid SARIF notification list")
                    for notification in notifications:
                        require(notification_level(run,inv,notification)!="error","Scanner error")
            results=run.get("results")
            require(isinstance(results,list),"No result collection")
            for result in results:
                count+=1
                rule=rule_for(tool,result)
                props=rule.get("properties",{})
                score=severity_for(rule)
                require(score is not None or "security" not in props.get("tags",[]),
                        "Unscored security finding")
                level=effective_level(run,result,rule)
                # Preserve the original severity gate for every reported result.
                # An ordinary rule with a lower/no score is still blocking at error level.
                if (score is not None and score>=7) or level=="error":
                    reason=score if score is not None and score>=7 else "error"
                    rule_id=rule["id"]
                    require(re.fullmatch(r"[A-Za-z0-9._/-]+",rule_id),"Invalid rule identifier")
                    blocked.add((rule_id,reason))
    return count,sorted(blocked,key=lambda entry:(entry[0],str(entry[1])))

if __name__=="__main__":
    try:
        count,blockers=check(sys.argv[1])
    except (ValueError,KeyError,TypeError,AttributeError,OSError) as exc:
        # Do not print result messages or the rejected raw document.
        raise SystemExit("Static scan incomplete: "+(str(exc) if type(exc) is ValueError else type(exc).__name__))
    for rule,reason in blockers:
        detail="effective level error" if reason=="error" else f"severity {reason}"
        print(f"Blocking CodeQL rule: {rule} ({detail})")
    print(f"CodeQL returned {count} results; {len(blockers)} blocking rule(s)")
    raise SystemExit(bool(blockers))
