import Cocoa
import ApplicationServices

func fail(_ message:String) -> Never {FileHandle.standardError.write(Data(message.utf8));exit(1)}
let args=Array(CommandLine.arguments.dropFirst())
guard args.count==5, UUID(uuidString:args[0]) != nil else {fail("设置参数无效")}
guard AXIsProcessTrustedWithOptions([kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary) else {fail("请在 Mac 系统设置 → 隐私与安全性 → 辅助功能中允许「Mac 对话模型设置」，再重试")}
guard let app=NSRunningApplication.runningApplications(withBundleIdentifier:"com.openai.codex").first else {fail("请打开 Mac 桌面 App")}
let root=AXUIElementCreateApplication(app.processIdentifier)
func attr(_ e:AXUIElement,_ key:String)->AnyObject?{
    var v:CFTypeRef?;AXUIElementCopyAttributeValue(e,key as CFString,&v);return v
}
func str(_ e:AXUIElement,_ key:String)->String {attr(e,key) as? String ?? ""}
func children(_ e:AXUIElement)->[AXUIElement]{attr(e,"AXChildren") as? [AXUIElement] ?? []}
func find(_ e:AXUIElement,_ predicate:(AXUIElement)->Bool)->AXUIElement?{
    if predicate(e){return e}
    for c in children(e){if let hit=find(c,predicate){return hit}}
    return nil
}
func window()->AXUIElement?{
    guard let w=(attr(root,"AXWindows") as? [AXUIElement])?.first,str(w,"AXTitle")==args[1], app.isActive else{return nil};return w
}
func element(_ role:String,_ test:(String)->Bool)->AXUIElement?{
    guard let w=window() else{return nil}
    return find(w){str($0,"AXRole")==role && test(str($0,"AXTitle"))}
}
func key(_ code:CGKeyCode){
    guard window() != nil else{fail("Mac 上的聊天已切换")}
    for down in [true,false]{CGEvent(keyboardEventSource:nil,virtualKey:code,keyDown:down)?.postToPid(app.processIdentifier)}
    Thread.sleep(forTimeInterval:0.2)
}
func tap(_ e:AXUIElement){
    guard window() != nil,let pv=attr(e,"AXPosition"),let sv=attr(e,"AXSize") else{fail("Mac 菜单已改变")}
    var p=CGPoint.zero;var s=CGSize.zero
    AXValueGetValue(pv as! AXValue,.cgPoint,&p);AXValueGetValue(sv as! AXValue,.cgSize,&s)
    p.x+=s.width/2;p.y+=s.height/2
    var hit:AXUIElement?
    AXUIElementCopyElementAtPosition(AXUIElementCreateSystemWide(),Float(p.x),Float(p.y),&hit)
    var cur=hit;var matches=false
    for _ in 0..<12 {
        guard let h=cur else{break};if CFEqual(h,e){matches=true;break}
        guard let parent=attr(h,"AXParent") else{break};cur=(parent as! AXUIElement)
    }
    var hitPid:pid_t=0
    if let h=hit{AXUIElementGetPid(h,&hitPid)}
    guard matches || (hitPid==app.processIdentifier && hit.map{str($0,"AXRole")}=="AXGroup") else{fail("模型菜单被遮挡，请在 Mac 解锁后重试")}
    for type in [CGEventType.leftMouseDown,.leftMouseUp]{CGEvent(mouseEventSource:nil,mouseType:type,mouseCursorPosition:p,mouseButton:.left)?.post(tap:.cghidEventTap)}
    Thread.sleep(forTimeInterval:0.28)
}
func menu()->AXUIElement {
    if let group=element("AXGroup",{$0=="选择推理强度"}){return group}
    guard let picker=element("AXPopUpButton",{$0.uppercased().contains("GPT-")}) else {fail("找不到当前聊天的模型菜单")}
    tap(picker)
    guard let group=element("AXGroup",{$0=="选择推理强度"}) else{fail("Mac 模型菜单未打开")}
    return group
}
func item(_ title:String)->AXUIElement? {element("AXMenuItem",{$0==title})}
func values(_ e:AXUIElement)->[String]{
    if str(e,"AXRole")=="AXStaticText"{return [str(e,"AXValue")]}
    return children(e).flatMap(values)
}
func norm(_ text:String)->String{text.lowercased().replacingOccurrences(of:" ",with:"-")}
let labels=["轻度":"low","标准":"medium","低":"low","中":"medium","高":"high","超高":"xhigh","极高":"xhigh","最高":"max","超强":"ultra"]
NSWorkspace.shared.open(URL(string:"codex://threads/"+args[0])!)
app.activate(options:[])
for _ in 0..<45 {if window() != nil{break};Thread.sleep(forTimeInterval:0.15)}
guard window() != nil else{fail("无法核对桌面窗口与目标聊天")}
Thread.sleep(forTimeInterval:0.45)
var group=menu()
guard let selector=item("选择模型") else{fail("模型选择器不可用")}
if !values(selector).contains(where:{norm($0)==args[2]}){
    tap(selector)
    guard let choice=element("AXMenuItem",{norm($0)==args[2]}) else{fail("桌面菜单未提供此模型")}
    tap(choice);group=menu()
}
guard let selected=item("选择模型"),values(selected).contains(where:{norm($0)==args[2]}) else{fail("模型未确认")}
let fast=args[4]=="priority"
if let toggle=item(fast ? "启用快速模式":"关闭快速模式") ?? (fast ? nil:(item("停用快速模式") ?? item("启用标准模式"))){
    tap(toggle);group=menu()
}
let enabled=item("关闭快速模式") != nil || item("停用快速模式") != nil || item("启用标准模式") != nil
guard (enabled && fast) || (!fast && item("启用快速模式") != nil) else{fail("桌面未确认速率")}
func effort()->String?{ guard let e=item("选择模型") else{return nil};return values(e).compactMap{labels[$0]}.first }
if effort() != args[3]{
    if let knob=item("强度"){tap(knob)};group=menu()
    let order=["low","medium","high","xhigh","max","ultra"]
    guard let target=order.firstIndex(of:args[3]) else{fail("未知思考强度")}
    for _ in 0..<7{
        guard let current=effort(),let at=order.firstIndex(of:current) else{fail("无法读取当前思考强度")}
        if at==target{break}
        guard let slider=find(group,{str($0,"AXRole")=="AXSlider"}) else{fail("当前模型未提供强度调节")}
        AXUIElementSetAttributeValue(slider,"AXFocused" as CFString,kCFBooleanTrue)
        key(at<target ? 124:123)
        if effort()==current{break}
    }
}
guard effort()==args[3] else{fail("此桌面菜单未提供所选强度，请选择其他档位")}
key(53)

print("confirmed")
