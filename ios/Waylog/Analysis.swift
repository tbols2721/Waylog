import Foundation
import CoreLocation

struct Trip: Identifiable {
    var id: String { first.id }
    var first: Point, last: Point
    var distance: Double
    var duration: Double {last.date.timeIntervalSince(first.date)}
}
struct Pattern: Identifiable {
    var id: String {best.id}
    var trips: [Trip]
    var best: Trip { trips.min { $0.duration<$1.duration }! }
    var detail: String {
        let slots=Dictionary(grouping:trips){Calendar.current.component(.hour,from:$0.first.date)}
        func average(_ group:[Trip]) -> Double {group.reduce(0){$0+$1.duration}/Double(group.count)}
        let hour=slots.keys.min {average(slots[$0]!)<average(slots[$1]!)} ?? 0
        var label="\(trips.count) trips · Fastest \(elapsedText(best.duration)) · Best hour \(hour):00"
        if trips.count>=3,let last=trips.last {
            let mean=average(Array(trips.dropLast()))
            let typical=slots.values.map(\.count).max() ?? 0
            if abs(last.duration-mean)>max(120,mean*0.35) {label+=" · Unusual duration"}
            else if typical>=2 {label+=slots[Calendar.current.component(.hour,from:last.first.date)]?.count==1 ? " · Unusual departure" : " · Routine"}
        }
        return label
    }
}
struct Slowdown: Identifiable {
    var point: Point
    var seconds: Double
    var count=1
    var latest: Date
    var id: String {point.id}
}
struct Analysis {
    var distance=0.0,seconds=0.0,gain=0.0,loss=0.0
    var steps=0,stepSamples=0
    var modes=[String:Double](),visits=[String:Double]()
    var trips=[Trip](),patterns=[Pattern](),delays=[Slowdown]()
    var parking: Point?
    var discoveries=[Int64:Point]()
    var segments=[[Point]]()
    static func mode(_ speed: Double) -> String {
        speed<0.5 ? "Stationary" : speed<2.4 ? "Walking" : speed<7.5 ? "Cycling" : "Driving"
    }
    init(_ points:[Point]=[],places:[Place]=[]) {
        var prev: Point?,slow: Point?,alt: Double?,driving=0.0,leg=0.0,path=[Point]()
        func finish(_ points:[Point],_ d:Double) -> Trip? {
            guard let a=points.first,let b=points.last,points.count>1 else {return nil}
            return Trip(first:a,last:b,distance:d)
        }
        for p in points {
            if let n=p.localSteps {steps+=n;stepSamples+=1}
            if discoveries[p.cell]==nil {discoveries[p.cell]=p}
            if let last=prev,p.joins(last) {
                let dt=p.date.timeIntervalSince(last.date),meters=last.distance(p)
                distance+=meters;seconds+=dt;leg+=meters
                let v=(p.speedMetersPerSecond ?? 0)>0 ? p.speedMetersPerSecond! : meters/dt
                modes[Self.mode(v),default:0]+=dt
                if let place=places.first(where:{$0.contains(p)}) {visits[place.name,default:0]+=dt}
                if v>=7.5 {
                    if let site=slow {
                        let wait=last.date.timeIntervalSince(site.date)
                        if wait>=15 && wait<180 && site.distance(last)<100 {
                            if let i=delays.firstIndex(where:{$0.point.distance(site)<70}) {
                                if site.date.timeIntervalSince(delays[i].latest)>300 {delays[i].count+=1}
                                delays[i].seconds+=wait;delays[i].latest=site.date
                            } else {delays.append(.init(point:site,seconds:wait,latest:site.date))}
                        }
                    }
                    parking=nil;slow=nil;driving+=meters
                } else if driving>=100 && v<2.4 {
                    if slow==nil {slow=p}
                    if let site=slow {
                        let wait=p.date.timeIntervalSince(site.date),m=site.distance(p)
                        if (wait>=90 && m<60) || (wait>=20 && m>=32 && v>=0.5) {parking=site;driving=0}
                    }
                }
            } else {
                if let trip=finish(path,leg) {trips.append(trip)}
                if !path.isEmpty {segments.append(path)}
                leg=0;path=[];alt=nil;slow=nil;driving=0
            }
            if let h=p.altitudeMeters {
                if let previous=alt {
                    if abs(h-previous)>=3 {gain+=max(0,h-previous);loss+=max(0,previous-h);alt=h}
                } else {alt=h}
            } else {alt=nil}
            path.append(p);prev=p
        }
        if let trip=finish(path,leg) {trips.append(trip)}
        if !path.isEmpty {segments.append(path)}
        for trip in trips where trip.distance>=100 {
            if let index=patterns.firstIndex(where: { group in
                let start=group.trips[0]
                return start.first.distance(trip.first)<=250 && start.last.distance(trip.last)<=250
            }) {patterns[index].trips.append(trip)}
            else {patterns.append(.init(trips:[trip]))}
        }
        patterns.sort{$0.trips.count>$1.trips.count}
        delays=delays.filter{$0.count>1}.sorted{$0.seconds>$1.seconds}
    }
}

struct Direction {
    enum Mode {case ghost,back,park}
    var mode: Mode
    var path: [Point]
    var index=0
    var start: Date?
    var marker: Point?
    var message="Start tracking for directions"
    mutating func update(_ p:Point, units:MeasurementUnits = .metric) {
        guard let first=path.first else {return}
        if mode == .ghost {
            if start==nil && p.distance(first)>45 {marker=first;message="To start · \(distanceText(p.distance(first),units:units)) · \(p.bearing(first))°";return}
            if start==nil {start=p.date}
            let t=p.date.timeIntervalSince(start!)
            var lo=0,hi=path.count-1
            while lo<hi {
                let mid=(lo+hi)/2
                if path[mid].date.timeIntervalSince(first.date)<t {lo=mid+1} else {hi=mid}
            }
            marker=path[lo]
            let nearest=path[max(0,index-3)..<min(index+120,path.count)].indices.min{p.distance(path[$0])<p.distance(path[$1])} ?? index
            guard p.distance(path[nearest])<=80 else {message="Off reference route";return}
            index=nearest
            let delta=path[index].date.timeIntervalSince(first.date)-t
            message="Ghost · "+(abs(delta)<1 ? "Together" : elapsedText(abs(delta))+(delta>0 ? " ahead":" behind"))
        } else {
            while index+1<path.count && p.distance(path[index])<18 {index+=1}
            let target=path[index]
            marker=target
            message=p.distance(target)<18 ? "Near destination" : "\(distanceText(p.distance(target),units:units)) · \(p.bearing(target))° true"
        }
    }
}
