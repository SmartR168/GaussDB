package expt.db.finance;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

public final class ApiServer {
    private final Service service;
    private final Reports reports;
    public ApiServer(DBUtils db) { service=new Service(db); reports=new Reports(db); }
    private static String escape(String value) {
        StringBuilder out=new StringBuilder();
        for(char ch:value.toCharArray()) {
            if(ch=='"' || ch=='\\') out.append('\\').append(ch);
            else if(ch=='\n') out.append("\\n");
            else if(ch<0x20) out.append(String.format("\\u%04x",(int)ch));
            else out.append(ch);
        }
        return out.toString();
    }
    static String json(List<Map<String,Object>> rows) {
        StringJoiner array=new StringJoiner(",","[","]");
        for(Map<String,Object> row:rows) {
            StringJoiner object=new StringJoiner(",","{","}");
            for(Map.Entry<String,Object> cell:row.entrySet()) {
                Object value=cell.getValue();
                String text=value instanceof Number?value.toString():value==null?"null":"\""+escape(value.toString().trim())+"\"";
                object.add("\""+escape(cell.getKey())+"\":"+text);
            }
            array.add(object.toString());
        }
        return array.toString();
    }
    private static Map<String,String> parameters(URI uri) {
        Map<String,String> values=new LinkedHashMap<>();
        String query=uri.getRawQuery();
        if(query==null) return values;
        for(String pair:query.split("&")) {
            int split=pair.indexOf('=');
            if(split>0) values.put(URLDecoder.decode(pair.substring(0,split),StandardCharsets.UTF_8),
                URLDecoder.decode(pair.substring(split+1),StandardCharsets.UTF_8));
        }
        return values;
    }
    private static void send(HttpExchange exchange,int status,String type,String body) throws IOException {
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type",type+"; charset=utf-8");
        exchange.sendResponseHeaders(status,bytes.length);
        try(OutputStream out=exchange.getResponseBody()) { out.write(bytes); }
    }
    private List<Map<String,Object>> route(String path,Map<String,String> parameters) throws Exception {
        switch(path) {
            case "/api/clients": return service.clients();
            case "/api/products": return service.products();
            case "/api/quotas": return service.quotas();
            case "/api/balances": return service.balances(Integer.parseInt(parameters.get("client")));
            case "/api/flows": return service.flows(Integer.parseInt(parameters.get("client")));
            case "/api/incomes": return service.incomes(Integer.parseInt(parameters.get("client")));
            case "/api/events": return service.events(Integer.parseInt(parameters.get("client")));
            case "/api/audit": return service.audits(Integer.parseInt(parameters.getOrDefault("limit","20")));
            case "/api/reports/client": return reports.run("client",null,null);
            case "/api/reports/product": return reports.run("product",null,null);
            case "/api/reports/month": return reports.run("month",
                LocalDate.parse(parameters.getOrDefault("start","2018-07-01")),
                LocalDate.parse(parameters.getOrDefault("end","2018-08-01")));
            default: return null;
        }
    }
    private void handle(HttpExchange exchange) throws IOException {
        try {
            if(!"GET".equals(exchange.getRequestMethod())) { send(exchange,405,"application/json","{\"error\":\"Only GET is served\"}"); return; }
            String path=exchange.getRequestURI().getPath();
            if("/".equals(path) || "/index.html".equals(path)) { send(exchange,200,"text/html",PAGE); return; }
            List<Map<String,Object>> rows=route(path,parameters(exchange.getRequestURI()));
            if(rows==null) { send(exchange,404,"application/json","{\"error\":\"Unknown endpoint\"}"); return; }
            send(exchange,200,"application/json",json(rows));
        } catch(NumberFormatException | NullPointerException e) {
            send(exchange,400,"application/json","{\"error\":\"Missing or invalid query parameter\"}");
        } catch(Exception e) {
            send(exchange,500,"application/json","{\"error\":\""+escape(String.valueOf(e.getMessage()))+"\"}");
        }
    }
    public void start(int port) throws IOException {
        // Loopback only: the read-only service is reachable from the lab host, never from the VPC.
        HttpServer server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),port),0);
        server.createContext("/",this::handle);
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4));
        server.start();
        System.out.println("API_SERVER_STARTED http://127.0.0.1:"+port+"/  (read-only; Ctrl+C to stop)");
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=1 && args.length!=2) throw new IllegalArgumentException("Usage: ApiServer config/db.properties [port]");
        int port=args.length==2?Integer.parseInt(args[1]):8080;
        DBUtils db=DBUtils.interactive(Path.of(args[0]));
        new ApiServer(db).start(port);
    }
    private static final String PAGE="<!DOCTYPE html><html lang=\"zh\"><head><meta charset=\"utf-8\">"
        +"<title>GaussDB 金融场景只读看板</title><style>"
        +"body{font-family:system-ui,sans-serif;margin:24px;color:#222}"
        +"button{margin:2px;padding:6px 10px;cursor:pointer}"
        +"table{border-collapse:collapse;margin-top:12px;font-size:14px}"
        +"th,td{border:1px solid #bbb;padding:4px 8px;text-align:left}"
        +"th{background:#eee}#bar{margin-bottom:8px}label{margin-right:12px}"
        +"</style></head><body><h2>GaussDB 金融场景只读看板</h2>"
        +"<div id=\"bar\"><label>客户编号 <input id=\"client\" value=\"1\" size=\"6\"></label>"
        +"<label>起日 <input id=\"start\" value=\"2018-07-01\" size=\"10\"></label>"
        +"<label>止日 <input id=\"end\" value=\"2018-08-01\" size=\"10\"></label></div>"
        +"<div><button onclick=\"load('/api/clients')\">客户列表</button>"
        +"<button onclick=\"load('/api/reports/client')\">客户资产汇总</button>"
        +"<button onclick=\"load('/api/reports/product')\">产品持仓</button>"
        +"<button onclick=\"month()\">月度统计</button>"
        +"<button onclick=\"load('/api/quotas')\">额度与利率</button>"
        +"<button onclick=\"byClient('/api/balances')\">卡余额</button>"
        +"<button onclick=\"byClient('/api/flows')\">资金流水</button>"
        +"<button onclick=\"byClient('/api/incomes')\">收益结算</button>"
        +"<button onclick=\"byClient('/api/events')\">交易事件</button>"
        +"<button onclick=\"load('/api/audit?limit=20')\">审计日志</button></div>"
        +"<div id=\"out\"></div><script>"
        +"function byClient(p){load(p+'?client='+encodeURIComponent(document.getElementById('client').value))}"
        +"function month(){load('/api/reports/month?start='+encodeURIComponent(document.getElementById('start').value)"
        +"+'&end='+encodeURIComponent(document.getElementById('end').value))}"
        +"async function load(url){const o=document.getElementById('out');o.textContent='加载中…';"
        +"try{const r=await fetch(url);const d=await r.json();"
        +"if(!r.ok){o.textContent='错误：'+(d.error||r.status);return}"
        +"if(!d.length){o.textContent='(0 rows)';return}"
        +"const k=Object.keys(d[0]);let h='<table><tr>'+k.map(x=>'<th>'+x+'</th>').join('')+'</tr>';"
        +"for(const row of d){h+='<tr>'+k.map(x=>'<td>'+(row[x]===null?'':String(row[x]))+'</td>').join('')+'</tr>'}"
        +"o.innerHTML=h+'</table><p>('+d.length+' rows)</p>'}catch(e){o.textContent='请求失败：'+e}}"
        +"load('/api/clients');</script></body></html>";
}
