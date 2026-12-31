import Foundation
import Security
import CryptoKit
import CommonCrypto

struct Destination: Codable {
    var repo, token, phrase, folder: String
    var repoId: Int64
    static let key="ios.waylog.private.destination"
    static var query:[String:Any] {
        [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:key,kSecAttrAccount as String:"daily"]
    }
    func store() throws {
        let body=try JSONEncoder().encode(self)
        var q=Self.query
        q[kSecAttrAccessible as String]=kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        q[kSecValueData as String]=body
        let status=SecItemAdd(q as CFDictionary,nil)
        if status==errSecDuplicateItem {
            guard SecItemUpdate(Self.query as CFDictionary,[kSecValueData as String:body] as CFDictionary)==errSecSuccess else {throw LogError.storage}
        } else if status != errSecSuccess {throw LogError.storage}
    }
    static func get() throws -> Destination {
        var q=query
        q[kSecReturnData as String]=true
        var result:CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary,&result)==errSecSuccess,let data=result as? Data else {throw LogError.storage}
        return try JSONDecoder().decode(Self.self,from:data)
    }
    static func forget() { SecItemDelete(query as CFDictionary) }

    static func encrypted(_ json:Data,pass:String) throws -> Data {
        guard pass.count>=12 else {throw LogError.invalid}
        var random=[UInt8](repeating:0,count:28)
        guard SecRandomCopyBytes(kSecRandomDefault,28,&random)==errSecSuccess else {throw LogError.storage}
        var key=[UInt8](repeating:0,count:32)
        let status=pass.withCString { chars in
            CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2),chars,pass.utf8.count,random,16,
                                  CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),600000,&key,32)
        }
        guard status==kCCSuccess else {throw LogError.storage}
        let header=Data("WAYLOG02".utf8)+Data(random)
        let sealed=try AES.GCM.seal(json,using:SymmetricKey(data:key),nonce:AES.GCM.Nonce(data:random.suffix(12)),authenticating:header)
        return header+sealed.ciphertext+sealed.tag
    }
    func request(_ suffix:String,_ content:Data?=nil) async throws -> (Int,Data) {
        guard repo.range(of:"^[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_][A-Za-z0-9._-]{0,99}$",options:.regularExpression) != nil,
              token.range(of:"^[A-Za-z0-9_]{20,}$",options:.regularExpression) != nil,
              let url=URL(string:"https://api.github.com/repos/"+repo+suffix) else {throw LogError.invalid}
        var req=URLRequest(url:url,timeoutInterval:25)
        req.setValue("Bearer "+token,forHTTPHeaderField:"Authorization")
        req.setValue("application/vnd.github+json",forHTTPHeaderField:"Accept")
        if let content {req.httpMethod="PUT";req.httpBody=content;req.setValue("application/json",forHTTPHeaderField:"Content-Type")}
        let http=URLSession(configuration:.ephemeral,delegate:NoRedirect(),delegateQueue:nil)
        defer {http.finishTasksAndInvalidate()}
        let (data,response)=try await http.data(for:req)
        guard let result=response as? HTTPURLResponse else {throw LogError.upload}
        return (result.statusCode,data)
    }
    func verify() async throws -> Int64 {
        let (status,data)=try await request("")
        guard status==200,let info=try JSONSerialization.jsonObject(with:data) as? [String:Any],
              info["private"] as? Bool==true, info["visibility"] as? String=="private",
              (info["full_name"] as? String)?.lowercased()==repo.lowercased(),
              let id=info["id"] as? Int64,id>0,repoId==0 || id==repoId else {throw LogError.upload}
        return id
    }
    func send(_ data:Data,day:String) async throws {
        let payload=try Self.encrypted(data,pass:phrase)
        let body=try JSONSerialization.data(withJSONObject:["message":"Waylog "+day,"content":payload.base64EncodedString()])
        let path="/contents/waylog/\(folder)/\(day).wlg"
        _=try await verify()
        let (existing,_)=try await request(path)
        if existing==200 {return}
        guard existing==404 else {throw LogError.upload}
        _=try await verify()
        guard try await request(path,body).0==201 else {throw LogError.upload}
    }
}
private final class NoRedirect:NSObject,URLSessionTaskDelegate {
    func urlSession(_ session:URLSession,task:URLSessionTask,willPerformHTTPRedirection response:HTTPURLResponse,
                    newRequest request:URLRequest,completionHandler:@escaping (URLRequest?)->Void) {completionHandler(nil)}
}
extension Recorder {
    func syncIfDue(force:Bool=false) async {
        let d=UserDefaults.standard
        guard !syncing,d.bool(forKey:"daily"),let first=d.object(forKey:"nextDay") as? Date else {return}
        if !force && d.double(forKey:"retry")>Date().timeIntervalSince1970 {return}
        let cal=Calendar.current,today=cal.startOfDay(for:Date())
        guard first<today else {if force {syncState="No completed days pending."};return}
        syncing=true;defer{syncing=false}
        let stamp=DateFormatter()
        stamp.locale=Locale(identifier:"en_US_POSIX");stamp.dateFormat="yyyy-MM-dd"
        do {
            let config=try Destination.get()
            var cursor=first
            for _ in 0..<7 {
                guard cursor<today,d.bool(forKey:"daily"),let end=cal.date(byAdding:.day,value:1,to:cursor),end<=today else {break}
                let key=stamp.string(from:cursor)
                let range=Period(start:cursor,end:end,title:key)
                let data=try await database.export(range,places:try exportPlaces())
                if !((try JSONDecoder().decode(RouteFile.self,from:data)).points.isEmpty) {
                    guard d.bool(forKey:"daily"),!Task.isCancelled else {return}
                    try await config.send(data,day:key)
                }
                cursor=end;d.set(cursor,forKey:"nextDay")
            }
            syncState="Checked completed days."
        } catch {
            d.set(Date().addingTimeInterval(3600).timeIntervalSince1970,forKey:"retry")
            syncState="Sync pending. Check network, key and private repository."
        }
    }
}
