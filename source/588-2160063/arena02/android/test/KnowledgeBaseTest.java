package com.quizbuzzer.kolyademo;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
/** The in-app help: parses, every cross-link resolves, search finds the obvious article first. */
public final class KnowledgeBaseTest {
 static int checks;static void check(boolean x,String why){checks++;if(!x)throw new AssertionError(why);}
 static String first(KnowledgeBase kb,String q){List<KnowledgeBase.Hit> h=kb.search(q);return h.isEmpty()?"":h.get(0).article.title;}
 public static void main(String[] a)throws Exception{
  KnowledgeBase kb=KnowledgeBase.parse(new String(Files.readAllBytes(Paths.get("assets/help/uk.txt")),StandardCharsets.UTF_8));
  check(kb.categories.size()>=9,"categories: "+kb.categories.size());
  check(kb.size()>=40,"articles: "+kb.size());
  check(kb.brokenLinks().isEmpty(),"broken links: "+kb.brokenLinks());
  Set<String> titles=new HashSet<>();
  for(KnowledgeBase.Category c:kb.categories){
   check(!c.articles.isEmpty(),"empty category "+c.title);
   check(c.icon>=0&&c.icon<=18&&c.icon!=8,"icon of "+c.title);
   for(KnowledgeBase.Article x:c.articles){
    check(titles.add(x.title.toLowerCase(Locale.ROOT)),"duplicate title "+x.title);
    check(!x.keywords.isEmpty(),"keywords missing: "+x.title);
    check(x.plain().trim().length()>40,"article too thin: "+x.title);
   }
  }
  for(String p:KnowledgeBase.POPULAR)check(kb.find(p)!=null,"popular article missing: "+p);
  check(first(kb,"кнопка ведучого").equals("Кнопка ведучого: жести"),"host button: "+first(kb,"кнопка ведучого"));
  check(first(kb,"wifi").equals("Wi‑Fi лампи"),"wifi: "+first(kb,"wifi"));
  check(first(kb,"Wi-Fi").startsWith("Wi‑Fi")||first(kb,"Wi-Fi").startsWith("Пульт"),"Wi-Fi hyphen: "+first(kb,"Wi-Fi"));
  check(first(kb,"фальстарт").equals("Фальстарт"),"false start: "+first(kb,"фальстарт"));
  check(first(kb,"акумулятор").equals("Безпека акумуляторів"),"battery safety: "+first(kb,"акумулятор"));
  check(first(kb,"проектор").equals("Гра на ноутбуці"),"projector: "+first(kb,"проектор"));
  check(first(kb,"кнопки").length()>0,"plural form finds articles");
  check(kb.search("абвгдежзик").isEmpty(),"nonsense finds nothing");
  check(kb.search("к").isEmpty(),"one letter does not search");
  // Safety article carries a warning block; no repair instructions for batteries.
  KnowledgeBase.Article safety=kb.find("Безпека акумуляторів");boolean warn=false;
  for(KnowledgeBase.Block b:safety.blocks)if(b.kind==KnowledgeBase.WARNING)warn=true;
  check(warn,"battery safety has a warning");
  String all=new String(Files.readAllBytes(Paths.get("assets/help/uk.txt")),StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
  for(String bad:new String[]{"паяльник","розберіть кнопку","замініть акумулятор"})check(!all.contains(bad),"unsafe instruction: "+bad);
  // Highlighting relies on norm() keeping string length.
  for(String s:new String[]{"Wi‑Fi — Пульт’s","USB‑C → HDMI"})check(KnowledgeBase.norm(s).length()==s.length(),"norm keeps length");
  System.out.println("knowledge base: "+kb.categories.size()+" categories, "+kb.size()+" articles, "+checks+" checks passed");
 }
}
