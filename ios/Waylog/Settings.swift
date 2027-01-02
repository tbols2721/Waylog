import SwiftUI
import CoreMotion
import HealthKit

struct SettingsView:View {
    @EnvironmentObject var log:Recorder
    @Environment(\.dismiss) var done
    @AppStorage("appearance") private var appearance=Appearance.system
    @AppStorage("neon") private var neon=false
    @State var erase=false
    @State var eta=60
    @State private var profileRevision=0
    var body:some View {
        NavigationStack {
            Form {
                Section {
                    NavigationLink("Help & guide"){HelpGuideView()}
                    NavigationLink("What's new"){ChangelogView()}
                }
                Section("Display") {
                    Picker("Appearance", selection:Binding(get:{appearance},set:{appearance=$0;neon=false})) {
                        ForEach(Appearance.allCases,id:\.self) {mode in Text(mode.title).tag(mode)}
                    }.pickerStyle(.inline)
                    Picker("Measurement units",selection:$log.units) {
                        ForEach(MeasurementUnits.allCases,id:\.self) {mode in Text(mode.title).tag(mode)}
                    }.pickerStyle(.inline)
                    Text(log.units.title).accessibilityIdentifier("measurementUnitsValue")
                    Text("Display only. GPS fixes, saved places, privacy zones and exports keep their original units. Weather has separate units.").font(.footnote)
                    if neon {Button("Turn off ’80s mode"){neon=false}}
                    Text("System follows your iPhone. Flight Deck uses charcoal and green; recording and map sources stay unchanged. Satellite imagery retains its natural colors.").font(.footnote)
                }
                Section("Precise GPS") {
                    Stepper("Target · \(log.interval) seconds",value:$log.interval,in:1...300)
                    Button("Use five seconds"){log.interval=5}
                    NavigationLink("Recording profiles") {
                        List {
                            Text("Choose a fixed GPS interval before starting a trip. This does not start recording or change privacy settings.")
                            ForEach([("Walking",10),("Driving",3),("Travel",15)],id:\.0) { entry in
                                Section(entry.0) {
                                    let key="recordingProfile."+entry.0
                                    let stored=UserDefaults.standard.integer(forKey:key)
                                    let seconds=(1...300).contains(stored) ? stored : entry.1
                                    Button("Use profile · \(seconds) seconds") { log.interval=seconds }.disabled(log.recording)
                                        .accessibilityIdentifier("profile.use."+entry.0)
                                    Button("Save current interval (\(log.interval) s)") {
                                        UserDefaults.standard.set(log.interval,forKey:key)
                                        profileRevision += 1
                                    }.accessibilityIdentifier("profile.save."+entry.0)
                                }
                            }
                        }.id(profileRevision).navigationTitle("Recording profiles")
                    }
                    Text("Start in the foreground. iOS decides when fixes arrive and shows a location indicator in the background. Closing the app ends recording.").font(.footnote)
                    NavigationLink("Steps & Health"){HealthView()}
                    NavigationLink("Encrypted daily GitHub export"){BackupView()}
                }
                Section("Trip battery estimate") {
                    Stepper("Trip · \(eta) minutes",value:$eta,in:5...720,step:5)
                    if let rate=log.rate(log.interval) {
                        Text(String(format:"%.1f%% per hour at %d s",rate,log.interval))
                        let charge=UIDevice.current.batteryLevel
                        if charge>=0 {
                            let remaining=Double(charge)*100-rate*Double(eta)/60
                            Text(String(format:"%.1f hours left · %.0f%% at arrival",Double(charge)*100/rate,max(0,remaining)))
                            if remaining<10 {Text("Battery may fall below 10% before arrival.").foregroundStyle(.orange)}
                        }
                    } else {Text("Learning this interval")}
                    ForEach((1...300).filter{log.rate($0) != nil},id:\.self){s in
                        LabeledContent("\(s) seconds",value:String(format:"%.1f%% / hour",log.rate(s) ?? 0))
                    }
                    Text("Whole-phone estimates from unplugged recordings of at least 30 minutes and 2 percentage points of drain. Other apps and the screen affect these numbers.").font(.footnote)
                }
                Section {
                    NavigationLink("Delete selected dates…"){HistoryDeletionView()}.disabled(log.recording)
                    Button("Erase recorded history",role:.destructive){erase=true}.disabled(log.recording)
                    Text("Clears GPS fixes and local steps. Saved places, checkpoints and existing files remain.").font(.footnote)
                }
            }.scrollContentBackground(FlightDeckPalette.active(appearance,neon:neon) ? .hidden : .automatic)
                .background(FlightDeckPalette.active(appearance,neon:neon) ? FlightDeckPalette.background : Color.clear)
                .navigationTitle("Settings").toolbar{Button("Done"){done()}}
                .onAppear {UIDevice.current.isBatteryMonitoringEnabled=true}
                .onDisappear {if !log.recording {UIDevice.current.isBatteryMonitoringEnabled=false}}
                .confirmationDialog("Permanently delete all local GPS history?",isPresented:$erase,titleVisibility:.visible) {
                    Button("Erase history",role:.destructive) {
                        Task {
                            do {try await log.database.erase();log.guide=nil;log.latest=nil;log.load(.recent());done()}
                            catch {log.problem="Unable to delete history."}
                        }
                    }
                }
        }
    }
}
/// Select a date range or a single continuous trip; no delete without a fresh preview.
struct HistoryDeletionView: View {
    @EnvironmentObject var log: Recorder
    @Environment(\.dismiss) private var done
    let trip: Trip?
    @State private var start=Calendar.current.startOfDay(for:Date())
    @State private var end=Calendar.current.startOfDay(for:Date())
    @State private var preview: RouteLog.DeletionPreview?
    @State private var confirming=false
    @State private var busy=false
    @State private var message=""
    init(trip: Trip?=nil){self.trip=trip}
    private func range() -> (Period,Int64?)? {
        if let trip {
            guard trip.first.sessionId==trip.last.sessionId else {return nil}
            return (.init(start:trip.first.date,end:trip.last.date.addingTimeInterval(0.001),title:"Trip"),trip.first.sessionId)
        }
        let calendar=Calendar.current,first=calendar.startOfDay(for:start)
        guard let until=calendar.date(byAdding:.day,value:1,to:calendar.startOfDay(for:end)),first<until else{return nil}
        return (.init(start:first,end:until,title:"Selected dates"),nil)
    }
    var body:some View {
        Form {
            Section("Scope") {
                if let trip {
                    Text(trip.first.date.formatted()+" through "+trip.last.date.formatted())
                    Text("Only GPS points in this recording session.").font(.footnote)
                } else {
                    DatePicker("From",selection:$start,displayedComponents:.date).disabled(busy).onChange(of:start){_,_ in preview=nil}
                    DatePicker("Through",selection:$end,displayedComponents:.date).disabled(busy).onChange(of:end){_,_ in preview=nil}
                    Text("Includes both calendar dates in the device's current time zone.").font(.footnote)
                }
            }
            Section {
                Button("Preview deletion") {
                    guard let (period,session)=range(),!log.recording else {message="Stop recording or choose valid dates.";return}
                    busy=true;message="";preview=nil
                    Task {
                        defer{busy=false}
                        do {preview=try await log.database.previewDeletion(period,session:session)}
                        catch {message="Unable to preview the selection."}
                    }
                }.disabled(busy||log.recording)
                if let p=preview {
                    Text("\(p.count) matching GPS points").font(.headline)
                    Button("Delete \(p.count) GPS points",role:.destructive){confirming=true}
                        .disabled(p.count==0||busy||log.recording)
                }
                if !message.isEmpty{Text(message)}
                Text("Saved places, checkpoints and prior exports or backups remain. GPS points and local steps stored with them will be removed. This cannot be undone.").font(.footnote)
            }
        }.navigationTitle(trip==nil ? "Delete selected dates" : "Delete trip")
            .confirmationDialog("Permanently delete selected GPS points?",isPresented:$confirming,titleVisibility:.visible) {
                Button("Delete confirmed points",role:.destructive){
                    guard let p=preview,!log.recording else {message="Stop recording and preview again.";return}
                    busy=true
                    Task {
                        defer{busy=false;preview=nil}
                        do {
                            let count=try await log.database.delete(p)
                            log.latest=nil;log.selected=nil;log.guide=nil;log.load(log.range)
                            message="Deleted \(count) GPS points."
                            if trip != nil {done()}
                        }catch{message="History changed or deletion failed. Preview again."}
                    }
                }
                Button("Cancel",role:.cancel){}
            } message: {
                if let p=preview {
                    Text("\(p.count) GPS points from "+p.period.start.formatted()+" to before "+p.period.end.formatted()+". Existing exported files remain.")
                }
            }
    }
}

struct BackupView:View {
    @EnvironmentObject var log:Recorder
    @AppStorage("daily") var enabled=false
    @State var repo=""
    @State var token=""
    @State var phrase=""
    @State var busy=false
    var body:some View {
        Form {
            Text("Off by default. Saves encrypted completed days from today onward to a private repository you control. Checks during recording and on launch. Protect the passphrase for the desktop viewer.")
            if enabled {
                Button("Check now"){Task {await log.syncIfDue(force:true)}}
                Button("Disable and forget credentials",role:.destructive) {
                    enabled=false;Destination.forget();log.syncState=""
                }.disabled(log.syncing)
            } else {
                TextField("owner/repository",text:$repo).textInputAutocapitalization(.never).autocorrectionDisabled()
                SecureField("Fine-grained token",text:$token)
                SecureField("Passphrase · 12+ characters",text:$phrase)
                Text("Use a token with Contents read/write only for this repository. Token and passphrase stay in this device’s Keychain. Health data is excluded.").font(.footnote)
                Button("Verify private repo and enable") {
                    busy=true
                    Task {
                        defer{busy=false}
                        do {
                            var d=Destination(repo:repo,token:token,phrase:phrase,folder:UUID().uuidString.lowercased(),repoId:0)
                            let identifier=try await d.verify()
                            guard !Task.isCancelled else {return}
                            d.repoId=identifier;try d.store()
                            UserDefaults.standard.set(Calendar.current.startOfDay(for:Date()),forKey:"nextDay")
                            UserDefaults.standard.removeObject(forKey:"retry")
                            enabled=true;token="";phrase="";log.syncState="Verified. First upload after midnight."
                        } catch {log.syncState="Check the private repository and token."}
                    }
                }.disabled(busy || phrase.count<12 || repo.isEmpty || token.isEmpty)
            }
            if !log.syncState.isEmpty {Text(log.syncState)}
        }.navigationTitle("Daily exports")
    }
}

struct HealthView:View {
    @EnvironmentObject var log:Recorder
    @State var results=[String]()
    @State var busy=false
    private let store=HKHealthStore()
    var body:some View {
        Form {
            Section("Phone pedometer") {
                Toggle("Count steps while recording",isOn:$log.countSteps).disabled(!CMPedometer.isStepCountingAvailable())
                Text(log.stats.stepSamples>0 ? "\(log.stats.steps) walking steps in this period" : "No step counts recorded for these dates.")
                Text("Uses Motion & Fitness between GPS fixes. Counts can be delayed or missed. Skips fast movement and recording gaps. Local counts are excluded from exports.").font(.footnote)
            }
            Section("Apple Health · \(log.range.title)") {
                #if WAYLOG_HEALTH
                Button("Choose access and read totals"){Task {await read()}}.disabled(busy || !HKHealthStore.isHealthDataAvailable())
                if busy {ProgressView()}
                ForEach(results,id:\.self){Text($0)}
                Text("Read-only. Totals may include Apple Watch readings. They stay in this view and are separate from Waylog steps. Limited to the last 30 days.").font(.footnote)
                #else
                Text("This build uses the phone pedometer. To read Apple Health, use the HealthKit configuration with a team that supports HealthKit.")
                #endif
            }
        }.navigationTitle("Steps & Health")
    }
    #if WAYLOG_HEALTH
    @MainActor func read() async {
        let metrics:[(HKQuantityTypeIdentifier,String,HKUnit,HKStatisticsOptions)]=[
            (.stepCount,"Steps",.count(),.cumulativeSum),
            (.distanceWalkingRunning,"Walking and running",.meter(),.cumulativeSum),
            (.flightsClimbed,"Floors",.count(),.cumulativeSum),
            (.activeEnergyBurned,"Active kcal",.kilocalorie(),.cumulativeSum),
            (.appleExerciseTime,"Exercise · min",.minute(),.cumulativeSum),
            (.heartRate,"Average bpm",HKUnit.count().unitDivided(by:.minute()),.discreteAverage),
            (.restingHeartRate,"Resting bpm",HKUnit.count().unitDivided(by:.minute()),.discreteAverage)]
        let sleep=HKCategoryType(.sleepAnalysis)
        var types=Set<HKObjectType>(metrics.map{HKQuantityType($0.0)})
        types.insert(sleep)
        let start=max(log.range.start,Date().addingTimeInterval(-30*86400)),end=min(log.range.end,Date())
        guard start<end else {results=["Select a period in the last 30 days."];return}
        busy=true;results=[];defer {busy=false}
        do {
            try await store.requestAuthorization(toShare:[],read:types)
            let predicate=HKQuery.predicateForSamples(withStart:start,end:end)
            for (id,title,unit,options) in metrics {
                let query=HKStatisticsQueryDescriptor(predicate:.quantitySample(type:HKQuantityType(id),predicate:predicate),options:options)
                let stats=try? await query.result(for:store)
                let q=options == .discreteAverage ? stats?.averageQuantity():stats?.sumQuantity()
                results.append(title+"  ·  "+(q.map {id == .distanceWalkingRunning ? log.units.distance($0.doubleValue(for:unit)) : String(format:"%.0f",$0.doubleValue(for:unit))} ?? "—"))
            }
            let query=HKSampleQueryDescriptor(predicates:[.categorySample(type:sleep,predicate:predicate)],sortDescriptors:[SortDescriptor(\.startDate)])
            let samples=try await query.result(for:store)
            var cursor=start,total=0.0
            for sample in samples where [1,3,4,5].contains(sample.value) {
                total+=max(0,min(end,sample.endDate).timeIntervalSince(max(cursor,sample.startDate)))
                cursor=max(cursor,sample.endDate)
            }
            results.append("Sleep  ·  "+(total>0 ? elapsedText(total):"—"))
        } catch {results.append("Some data is unavailable. Check Health permissions.")}
    }
    #endif
}

struct WeatherView:View {
    @EnvironmentObject var log:Recorder
    let point:Point
    @State var report=""
    @State var busy=false
    @AppStorage("imperial") var imperial=Locale.current.region?.identifier=="US"
    var body:some View {
        Form {
            Text(point.date.formatted())
            if !mayLoad {
                Text("Weather is off inside private zones.")
            } else {
                Toggle("Fahrenheit, mph, inches",isOn:$imperial)
                Text("Open-Meteo receives your IP address, the UTC date and coordinates rounded to 0.1°. These can reveal the surrounding area.")
                Button("Load hourly weather"){Task{await load()}}.disabled(busy)
                if busy {ProgressView()}
                Text(report)
                Link("Weather by Open-Meteo · CC BY 4.0",destination:URL(string:"https://open-meteo.com/")!)
            }
        }.navigationTitle("Weather")
    }
    private var mayLoad:Bool {
        !log.privacyUnavailable && !log.allPlaces.contains(where:{$0.privacy != 0 && $0.contains(point)})
    }
    @MainActor func load() async {
        guard mayLoad else {return}
        busy=true;defer{busy=false}
        let date=String(ISO8601DateFormatter().string(from:point.date).prefix(10))
        let base=point.date.timeIntervalSinceNow < -8*86400 ? "archive-api.open-meteo.com/v1/archive" : "api.open-meteo.com/v1/forecast"
        let params=String(format:"latitude=%.1f&longitude=%.1f",locale:Locale(identifier:"en_US_POSIX"),point.latitude,point.longitude)
        let units=imperial ? "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch":""
        let path="https://\(base)?\(params)&start_date=\(date)&end_date=\(date)&timeformat=unixtime&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,wind_speed_10m"+units
        guard let url=URL(string:path) else {return}
        do {
            let (data,_)=try await URLSession(configuration:.ephemeral).data(from:url)
            guard let root=try JSONSerialization.jsonObject(with:data) as? [String:Any],
                  let hours=root["hourly"] as? [String:[Any]],let labels=root["hourly_units"] as? [String:String] else {throw LogError.invalid}
            let i=Int(point.timestampMs/3600000%24)
            let fields=[("temperature_2m","Temperature"),("apparent_temperature","Feels like"),("relative_humidity_2m","Humidity"),("precipitation","Precipitation"),("wind_speed_10m","Wind")]
            report=fields.compactMap { key,name in
                guard let values=hours[key],values.indices.contains(i),let n=values[i] as? NSNumber else {return nil}
                return name+"  ·  "+n.stringValue+" "+(labels[key] ?? "")
            }.joined(separator:"\n")
            if report.isEmpty {throw LogError.unavailable}
        } catch {report="Weather unavailable for this hour."}
    }
}
