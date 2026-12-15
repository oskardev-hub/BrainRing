package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends lamp traffic through the Wi-Fi network that holds the lamp's subnet.
 * With Wi-Fi and mobile data both on, Android makes mobile data the default
 * network whenever the Wi-Fi has no Internet (a lamp router, a travel router,
 * the lamp's own access point). An unbound socket to 192.168.x.y then goes
 * nowhere and the console shows "reconnecting" forever. Sockets to an address
 * outside every Wi-Fi subnet keep the system's default route.
 */
final class LanRoute {
 private static final ConcurrentHashMap<Network,LinkProperties> wifi=new ConcurrentHashMap<>();
 private static boolean started;

 static synchronized void start(Context context){
  if(started)return;
  ConnectivityManager cm=(ConnectivityManager)context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
  if(cm==null)return;
  NetworkRequest request=new NetworkRequest.Builder()
      .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
      .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      .build();
  try{
   cm.registerNetworkCallback(request,new ConnectivityManager.NetworkCallback(){
    @Override public void onAvailable(Network n){LinkProperties p=cm.getLinkProperties(n);if(p!=null)wifi.put(n,p);}
    @Override public void onLinkPropertiesChanged(Network n,LinkProperties p){wifi.put(n,p);}
    @Override public void onLost(Network n){wifi.remove(n);}
   });
  }catch(RuntimeException denied){return;} // missing permission or too many callbacks: keep the default route
  started=true;
  ArenaOperatorLan.route=LanRoute::socket;
 }

 /** An unconnected socket, bound to the Wi-Fi network whose subnet contains the address. */
 static Socket socket(InetAddress target)throws IOException{
  Socket socket=new Socket();
  byte[] want=target.getAddress();
  // The lamp's own network, joined for this app only (LampWifiJoin), wins for its fixed address.
  Network joined=LampWifiJoin.network();
  if(joined!=null&&LampHotspot.ADDRESS.equals(target.getHostAddress())){
   try{joined.bindSocket(socket);ArenaOperatorLan.lastRoute="lamp-ap";return socket;}
   catch(IOException|RuntimeException refused){socket.close();socket=new Socket();}
  }
  for(java.util.Map.Entry<Network,LinkProperties> e:wifi.entrySet()){
   for(LinkAddress link:e.getValue().getLinkAddresses()){
    if(!ArenaOperatorLan.sameSubnet(want,link.getAddress().getAddress(),link.getPrefixLength()))continue;
    try{e.getKey().bindSocket(socket);ArenaOperatorLan.lastRoute="wifi";}
    catch(IOException|RuntimeException refused){socket.close();socket=new Socket();ArenaOperatorLan.lastRoute="default";} // e.g. a lockdown VPN
    return socket;
   }
  }
  ArenaOperatorLan.lastRoute=wifi.isEmpty()?"no-wifi":"default";
  return socket;
 }
 private LanRoute(){}
}
