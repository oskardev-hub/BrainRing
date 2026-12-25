package com.quizbuzzer.kolyademo;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Narrow adapter for the current lamp operator API. No DNS, redirects or browser TLS overrides. */
final class ArenaOperatorLan {
 static final String API="/arena/api/v2/";
 static final String ORIGINAL="/arena/og/api/";
 static final int ORIGINAL_DOC_LIMIT=12288,ORIGINAL_CMD_LIMIT=3072,ORIGINAL_GAME_LIMIT=40*1024;
 static final java.util.regex.Pattern ORIGINAL_TX=java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(ORIGINAL)+
     "tx\\?rev=[0-9]{1,10}&tx=[0-9]{1,10}(&score=1(&d[1-8]=-?[0-9]{1,6}){0,8})?"+
     "(&op=(question&q=[0-9]{1,10}&blocked=[0-9]{1,3}|stop(&qid=[0-9]{1,10})?|again&t=[1-8](&qid=[0-9]{1,10})?))?");
 // The hall reports which document it drew, missing files and edition state (0..3).
 static final java.util.regex.Pattern ORIGINAL_HALL_REPORT=java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(ORIGINAL)+
     "public\\?s=[0-9]{1,10}&m=[0-9]{1,4}&e=[0-3]");
 static final String SCENARIOS="/arena/scenarios/api/v1/";
 static final int REPLY_LIMIT=16384;
 static final int SCENARIO_REPLY_LIMIT=128*1024,SCENARIO_CHUNK_LIMIT=8192;
 static final class Reply {
  final int status; final byte[] body; final String cookie;
  final java.util.Map<String,String> headers;
  Reply(int status,byte[] body){this(status,body,null);}
  Reply(int status,byte[] body,String cookie){this(status,body,cookie,new java.util.HashMap<String,String>());}
  Reply(int status,byte[] body,String cookie,java.util.Map<String,String> headers){this.status=status;this.body=body;this.cookie=cookie;this.headers=java.util.Collections.unmodifiableMap(new java.util.HashMap<>(headers));}
 }
 /** Creates the socket for a lamp address; Android replaces it with a Wi-Fi-bound one (LanRoute). */
 interface Route{Socket open(InetAddress address)throws IOException;}
 static volatile Route route=address->new Socket();
 static Socket socket(String ip)throws IOException{return route.open(InetAddress.getByAddress(literal(ip)));}
 static Socket socket(InetAddress address)throws IOException{return route.open(address);}
 private static byte[] literal(String ip)throws IOException{
  if(!privateAddress(ip))throw new IOException("invalid lamp address");
  String[] p=ip.split("\\.");byte[] b=new byte[4];for(int i=0;i<4;i++)b[i]=(byte)Integer.parseInt(p[i]);return b;
 }
 /** Route of the last lamp socket: "wifi" (bound to the lamp's Wi-Fi) or "default". */
 static volatile String lastRoute="default";
 /** Short reason for the console; never an address, token or stack. */
 static String why(IOException e){
  String m=String.valueOf(e.getMessage());
  if(e instanceof SocketTimeoutException)return "timeout";
  if(e instanceof NoRouteToHostException||m.contains("ENETUNREACH")||m.contains("EHOSTUNREACH")||m.contains("unreachable"))return "unreachable";
  if(e instanceof ConnectException)return "refused";
  if(e instanceof EOFException||m.contains("reset")||m.contains("EPIPE"))return "reset";
  if(e instanceof SocketException)return "socket";
  return "io";
 }
 /** True when both IPv4 addresses lie in the same prefix (an IPv6 link never matches). */
 static boolean sameSubnet(byte[] a,byte[] b,int prefix){
  if(a==null||b==null||a.length!=4||b.length!=4||prefix<8||prefix>32)return false;
  for(int bit=0;bit<prefix;bit++){int m=0x80>>(bit&7);if((a[bit>>3]&m)!=(b[bit>>3]&m))return false;}
  return true;
 }
 static boolean privateAddress(String ip) {
  if(ip==null||!ip.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}"))return false;
  String[] p=ip.split("\\.");int a=Integer.parseInt(p[0]),b=Integer.parseInt(p[1]);
  for(String x:p)if(Integer.parseInt(x)>255)return false;
  return a==10||(a==172&&b>=16&&b<=31)||(a==192&&b==168)||(a==169&&b==254);
 }
 static String addressFromStatus(byte[] p) {
  if(p==null||p.length!=20||p[2]!=0||p[3]!=3||p[14]!=(byte)0xa7||p[15]!=1||p[16]!=(byte)0xc1)return "";
  int code=(p[17]&255)|((p[18]&255)<<8);
  String ip=(p[6]&255)+"."+(p[7]&255)+"."+(p[8]&255)+"."+(p[9]&255);
  return code>=1000&&code<=9999&&privateAddress(ip)?ip:"";
 }
 static boolean allowed(boolean audience,String method,String path,String token,String body) {
  if(path==null||token==null||body==null||(!token.isEmpty()&&!token.matches("[0-9a-f]{32}")))return false;
  if("GET".equals(method))return body.isEmpty()&&(path.equals(API+"public")||( !audience&&path.equals(API+"state")));
  return !audience&&"POST".equals(method)&&body.length()<=767&&body.matches("[A-Za-z0-9_.~*%&=+!()'\\-]*")&&
   (path.equals(API+"pair")||path.equals(API+"cmd")||path.equals(API+"logout"));
 }
 static Reply call(String ip,boolean audience,String method,String path,String token,String body)throws IOException {
  return call(ip,audience,method,path,token,body,"");
 }
 static Reply call(String ip,boolean audience,String method,String path,String token,String body,String cookie)throws IOException {
  if(!privateAddress(ip)||!allowed(audience,method,path,token,body)||!cookie.matches("([0-9a-f]{32})?"))throw new IOException("invalid operator request");
  byte[] bytes=body.getBytes(StandardCharsets.US_ASCII);
  try(Socket socket=socket(ip)){
   socket.connect(new InetSocketAddress(ip,80),1500);socket.setSoTimeout(3500);
   OutputStream out=socket.getOutputStream();
   String head=method+" "+path+" HTTP/1.1\r\nHost: "+ip+"\r\nX-BrainRing: 1\r\nConnection: close\r\n";
   if(!audience&&!token.isEmpty())head+="X-BR-Token: "+token+"\r\n";
   if(!audience&&path.equals(API+"pair")&&!cookie.isEmpty())head+="Cookie: br_web_http="+cookie+"\r\n";
   if(method.equals("POST"))head+="Content-Type: application/x-www-form-urlencoded\r\nContent-Length: "+bytes.length+"\r\n";
   out.write((head+"\r\n").getBytes(StandardCharsets.US_ASCII));out.write(bytes);out.flush();
   return parse(new BufferedInputStream(socket.getInputStream()));
  }
 }
 static boolean scenarioAllowed(boolean audience,String method,String path,String token,String contentType,byte[] bytes){
  if(path==null||token==null||bytes==null||(!token.isEmpty()&&!token.matches("[0-9a-f]{32}"))||bytes.length>SCENARIO_CHUNK_LIMIT)return false;
  if(!path.startsWith(SCENARIOS)||path.length()>512||!path.substring(SCENARIOS.length()).matches("[A-Za-z]+(?:\\?[A-Za-z0-9_.~%&=+!()'\\-]*)?"))return false;
  String endpoint=path.substring(SCENARIOS.length()).split("\\?",2)[0];
  if(audience)return "GET".equals(method)&&"public".equals(endpoint)&&bytes.length==0;
  if("GET".equals(method))return bytes.length==0&&java.util.Arrays.asList("hello","state","public","scenarios","scenario","question","history","journal","devices","panel").contains(endpoint);
  if(!"application/json".equals(contentType)&&!"application/octet-stream".equals(contentType)&&!"application/x-ndjson".equals(contentType))return false;
  if("POST".equals(method))return java.util.Arrays.asList("cmd","pair","logout","panel").contains(endpoint)||
   bytes.length==0&&path.matches(java.util.regex.Pattern.quote(SCENARIOS)+"scenario\\?upload=[0-9a-f]{24}&cancel=1");
  if("PUT".equals(method))return "scenario".equals(endpoint);
  return "DELETE".equals(method)&&bytes.length==0&&java.util.Arrays.asList("scenario","history").contains(endpoint);
 }
 static Reply callScenario(String ip,boolean audience,String method,String path,String token,String contentType,byte[] bytes,String cookie)throws IOException{
  if(!privateAddress(ip)||!scenarioAllowed(audience,method,path,token,contentType,bytes)||cookie==null||!cookie.matches("([0-9a-f]{32})?"))throw new IOException("invalid scenario request");
  try(Socket socket=socket(ip)){
   socket.connect(new InetSocketAddress(ip,80),1500);socket.setSoTimeout(5000);
   String head=method+" "+path+" HTTP/1.1\r\nHost: "+ip+"\r\nX-BrainRing: 1\r\nConnection: close\r\n";
   if(!audience&&!token.isEmpty())head+="X-BR-Token: "+token+"\r\n";
   if(!audience&&!cookie.isEmpty())head+="Cookie: br_web_http="+cookie+"\r\n";
   if(!"GET".equals(method))head+="Content-Type: "+contentType+"\r\nContent-Length: "+bytes.length+"\r\n";
   OutputStream out=socket.getOutputStream();out.write((head+"\r\n").getBytes(StandardCharsets.US_ASCII));out.write(bytes);out.flush();
   return parse(new BufferedInputStream(socket.getInputStream()),SCENARIO_REPLY_LIMIT);
  }
 }
 static boolean originalAllowed(boolean audience,String method,String path,String contentType,byte[] bytes){
  if(path==null||bytes==null)return false;
  if("GET".equals(method))return bytes.length==0&&
     (path.equals(ORIGINAL+"public")||ORIGINAL_HALL_REPORT.matcher(path).matches()||
      !audience&&(path.equals(ORIGINAL+"state")||path.equals(ORIGINAL+"game")));
  if(audience||!"POST".equals(method)||bytes.length==0)return false;
  // Text-only takeover copy of the game; the lamp validates it again.
  if(path.length()<=ORIGINAL.length()+40&&path.startsWith(ORIGINAL+"game?id="))
   return path.substring(ORIGINAL.length()).matches("game\\?id=g[a-z0-9]{1,31}")&&
       "application/json".equals(contentType)&&bytes.length<=ORIGINAL_GAME_LIMIT;
  if(path.equals(ORIGINAL+"cmd")){
   if(!"application/x-www-form-urlencoded".equals(contentType)||bytes.length>ORIGINAL_CMD_LIMIT)return false;
   return new String(bytes,StandardCharsets.US_ASCII).matches("[A-Za-z0-9_.~*%&=+!()'\\-]*");
  }
  // R5 transaction: document + optional score deltas + one button operation.
  if(path.length()<=ORIGINAL.length()+260&&ORIGINAL_TX.matcher(path).matches())
   return "application/json".equals(contentType)&&bytes.length<=ORIGINAL_DOC_LIMIT;
  return path.length()<=ORIGINAL.length()+120&&path.startsWith(ORIGINAL)&&
      path.substring(ORIGINAL.length()).matches("doc\\?rev=[0-9]{1,10}(&score=1(&d[1-8]=-?[0-9]{1,6}){0,8})?")&&
      "application/json".equals(contentType)&&bytes.length<=ORIGINAL_DOC_LIMIT;
 }
 static Reply callOriginal(String ip,boolean audience,String method,String path,String contentType,byte[] bytes,String cookie)throws IOException{
  if(!privateAddress(ip)||!originalAllowed(audience,method,path,contentType,bytes)||cookie==null||!cookie.matches("([0-9a-f]{32})?"))throw new IOException("invalid Original Show request");
  try(Socket socket=socket(ip)){
   socket.connect(new InetSocketAddress(ip,80),1500);socket.setSoTimeout(3500);
   String head=method+" "+path+" HTTP/1.1\r\nHost: "+ip+"\r\nX-BrainRing: 1\r\nConnection: close\r\n";
   if(!audience&&!cookie.isEmpty())head+="Cookie: br_web_http="+cookie+"\r\n";
   if("POST".equals(method))head+="Content-Type: "+contentType+"\r\nContent-Length: "+bytes.length+"\r\n";
   OutputStream out=socket.getOutputStream();out.write((head+"\r\n").getBytes(StandardCharsets.US_ASCII));out.write(bytes);out.flush();
   return parse(new BufferedInputStream(socket.getInputStream()),path.startsWith(ORIGINAL+"game")?ORIGINAL_GAME_LIMIT+4096:ORIGINAL_DOC_LIMIT+8192);
  }
 }
 static Reply parse(InputStream in)throws IOException {
  return parse(in,REPLY_LIMIT);
 }
 static Reply parse(InputStream in,int limit)throws IOException {
  try {
   String[] status=line(in).split(" ",3);
   if(status.length<2||!status[0].startsWith("HTTP/")||!status[1].matches("[1-5][0-9][0-9]"))throw new IOException("invalid status");
   int code=Integer.parseInt(status[1]),length=-1;boolean chunked=false;String cookie=null;
   java.util.Map<String,String> headers=new java.util.HashMap<>();
   for(int i=0;;i++){
    String line=line(in);if(line.isEmpty())break;if(i==48)throw new IOException("too many headers");
    int split=line.indexOf(':');if(split<1)throw new IOException("invalid header");
    String key=line.substring(0,split).toLowerCase(Locale.ROOT),value=line.substring(split+1).trim();
    if(key.equals("content-length")){length=Integer.parseInt(value);if(length<0||length>limit)throw new IOException("too large");}
    else if(key.equals("transfer-encoding"))chunked="chunked".equalsIgnoreCase(value);
    else if(key.equals("x-total")||key.equals("content-type"))headers.put(key,value);
    else if(key.equals("set-cookie")&&value.startsWith("br_web_http=")){
     String raw=value.split(";",2)[0].substring("br_web_http=".length());
     if(raw.matches("([0-9a-f]{32})?"))cookie=raw;
    }
   }
   ByteArrayOutputStream body=new ByteArrayOutputStream();
   if(code==204||code==304)return new Reply(code,new byte[0],cookie,headers);
   if(chunked){
    for(int c=0;c<256;c++){
     int n=Integer.parseInt(line(in).split(";",2)[0].trim(),16);
     if(n==0)return new Reply(code,body.toByteArray(),cookie,headers);
     if(n<0||n>limit-body.size())throw new IOException("too large");
     copy(in,body,n);if(!line(in).isEmpty())throw new IOException("invalid chunk");
    }
    throw new IOException("too many chunks");
   }else if(length>=0)copy(in,body,length);
   else{byte[] buffer=new byte[2048];for(int n;(n=in.read(buffer))>=0;){if(n>limit-body.size())throw new IOException("too large");body.write(buffer,0,n);}}
   return new Reply(code,body.toByteArray(),cookie,headers);
  }catch(NumberFormatException invalid){throw new IOException("invalid HTTP length",invalid);}
 }
 private static String line(InputStream in)throws IOException{
  StringBuilder out=new StringBuilder();
  for(int c;(c=in.read())!='\n';){
   if(c<0)throw new EOFException();
   if(c!='\r')out.append((char)c);
   if(out.length()>1024)throw new IOException("HTTP header too long");
  }
  return out.toString();
 }
 private static void copy(InputStream in,OutputStream out,int n)throws IOException{
  byte[] b=new byte[Math.min(Math.max(n,1),2048)];
  while(n>0){int got=in.read(b,0,Math.min(n,b.length));if(got<0)throw new EOFException();out.write(b,0,got);n-=got;}
 }
 private ArenaOperatorLan(){}
}
