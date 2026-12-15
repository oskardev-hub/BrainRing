import com.quizbuzzer.kolyademo.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class TeamNamesTest {
 static void roundtrip(String name)throws Exception{
  byte[] value=name.getBytes(StandardCharsets.UTF_8),joined=new byte[value.length];
  for(byte[] p:TeamNames.packets(2,name)){
   if(p.length!=20||p[0]!=0x4e||p[1]!=4||p[2]!=2||(p[4]&255)!=value.length)throw new AssertionError();
   int offset=p[3]&255;System.arraycopy(p,5,joined,offset,Math.min(12,value.length-offset));
   int check=0;for(byte b:p)check^=b;if(check!=0)throw new AssertionError();
  }
  if(!Arrays.equals(joined,value)||!name.equals(TeamNames.decode(joined)))throw new AssertionError();
  Game game=new Game();game.names[2]=name;String stored=GameCodec.encode(game,1);
  if(!name.equals(GameCodec.decode(stored,2).names[2])||!name.equals(RehearsalFile.decode(stored,2).names[2]))throw new AssertionError("long label lost during save/import");
 }
 public static void main(String[] args)throws Exception{
  roundtrip("Сині блискавки 💡");roundtrip(String.join("",Collections.nCopies(40,"Ї")));roundtrip(String.join("",Collections.nCopies(24,"🌟")));
  for(byte[] invalid:new byte[][]{new byte[0],"  ".getBytes(StandardCharsets.UTF_8),{(byte)0xc0,(byte)0xaf},{(byte)0xed,(byte)0xa0,(byte)0x80},"bad\nname".getBytes(StandardCharsets.UTF_8),String.join("",Collections.nCopies(41,"a")).getBytes(StandardCharsets.UTF_8),String.join("",Collections.nCopies(25,"🌟")).getBytes(StandardCharsets.UTF_8)})
   if(TeamNames.decode(invalid)!=null)throw new AssertionError();
  for(String name:new String[]{"bad\ud800","bad\udc00"})try{TeamNames.packets(0,name);throw new AssertionError("surrogate accepted");}catch(IllegalArgumentException expected){}
  try{TeamNames.packets(Game.MAX_TEAMS,"Team");throw new AssertionError();}catch(IllegalArgumentException expected){}
  System.out.println("PASS UTF-8 name frames, 40-codepoint/96-byte limits, persistence/import and malformed Unicode");
 }
}
