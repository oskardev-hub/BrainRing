package com.quizbuzzer.kolyademo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
/**
 * The offline help: categories of articles parsed from assets/help/uk.txt and
 * a ranked search over titles, keywords and text. Pure Java (no Android types)
 * so it is tested on the JVM. Format, one item per line:
 *   = Category | icon | note     ## Article     ? keywords
 *   text  - bullet  1. step  > tip  ! warning  -> Linked article title
 */
final class KnowledgeBase {
 static final int TEXT=0,BULLET=1,STEP=2,TIP=3,WARNING=4,LINK=5;
 static final class Block{final int kind;final String text;Block(int k,String t){kind=k;text=t;}}
 static final class Article{
  final Category category;final String title;String keywords="";final List<Block> blocks=new ArrayList<>();
  Article(Category c,String t){category=c;title=t;}
  String plain(){StringBuilder b=new StringBuilder();for(Block x:blocks)if(x.kind!=LINK)b.append(x.text).append('\n');return b.toString();}
 }
 static final class Category{
  final String title,note;final int icon;final List<Article> articles=new ArrayList<>();
  Category(String t,int i,String n){title=t;icon=i;note=n;}
 }
 static final class Hit implements Comparable<Hit>{
  final Article article;final int score;final String snippet;
  Hit(Article a,int s,String n){article=a;score=s;snippet=n;}
  public int compareTo(Hit o){return o.score!=score?o.score-score:article.title.compareTo(o.article.title);}
 }
 /** Shown first on the help home page. */
 static final String[] POPULAR={"Перше підключення","Класична гра: швидкий старт",
     "Гра на ноутбуці","Пульт ведучого на телефоні","Кнопка ведучого: жести","Кнопка не реагує",
     "Запит доступу від браузера","Оновлення ПЗ"};
 final List<Category> categories=new ArrayList<>();

 static KnowledgeBase parse(String source){
  KnowledgeBase kb=new KnowledgeBase();Category c=null;Article a=null;
  for(String raw:source.split("\n")){
   String line=raw.trim();
   if(line.isEmpty()||line.startsWith("# "))continue;
   if(line.startsWith("= ")){
    String[] p=line.substring(2).split("\\|");
    int icon=0;try{icon=p.length>1?Integer.parseInt(p[1].trim()):0;}catch(NumberFormatException ignored){}
    c=new Category(p[0].trim(),icon,p.length>2?p[2].trim():"");kb.categories.add(c);a=null;continue;
   }
   if(line.startsWith("## ")){if(c==null)throw new IllegalArgumentException("article before category: "+line);a=new Article(c,line.substring(3).trim());c.articles.add(a);continue;}
   if(a==null)throw new IllegalArgumentException("text outside an article: "+line);
   if(line.startsWith("? "))a.keywords=line.substring(2).trim();
   else if(line.startsWith("-> "))a.blocks.add(new Block(LINK,line.substring(3).trim()));
   else if(line.startsWith("- "))a.blocks.add(new Block(BULLET,line.substring(2).trim()));
   else if(line.startsWith("> "))a.blocks.add(new Block(TIP,line.substring(2).trim()));
   else if(line.startsWith("! "))a.blocks.add(new Block(WARNING,line.substring(2).trim()));
   else if(line.matches("[0-9]{1,2}\\. .*"))a.blocks.add(new Block(STEP,line.substring(line.indexOf(' ')+1).trim()));
   else a.blocks.add(new Block(TEXT,line));
  }
  return kb;
 }
 Article find(String title){for(Category c:categories)for(Article a:c.articles)if(a.title.equalsIgnoreCase(title))return a;return null;}
 int size(){int n=0;for(Category c:categories)n+=c.articles.size();return n;}
 /** Links that point nowhere: checked by the tests so the help never has dead ends. */
 List<String> brokenLinks(){
  List<String> out=new ArrayList<>();
  for(Category c:categories)for(Article a:c.articles)for(Block b:a.blocks)if(b.kind==LINK&&find(b.text)==null)out.add(a.title+" -> "+b.text);
  return out;
 }

 /** Lower case, one apostrophe, і/ї/є kept, hyphens and dashes as spaces. */
 static String norm(String s){
  return s.toLowerCase(Locale.ROOT).replace('’','\'').replace('ʼ','\'').replace('`','\'').replace('‑','-').replace('–',' ').replace('—',' ').replace('ё','е');
 }
 /** Every word of the query must occur (as a word start) in the article; title and keywords weigh more. */
 List<Hit> search(String query){
  List<Hit> hits=new ArrayList<>();
  String q=norm(query).trim();if(q.length()<2)return hits;
  String[] words=q.split("[\\s,.;:!?()]+");
  for(Category c:categories)for(Article a:c.articles){
   String title=norm(a.title),keys=norm(a.keywords),body=norm(a.plain()),cat=norm(c.title);int score=0;boolean all=true;
   for(String w:words){
    if(w.isEmpty())continue;
    int s=(starts(title,w)?12:0)+(starts(keys,w)?6:0)+(starts(cat,w)?3:0)+(starts(body,w)?2:0);
    if(s==0&&w.length()>=4){String stem=w.substring(0,w.length()-1);s=(starts(title,stem)?6:0)+(starts(keys,stem)?3:0)+(starts(body,stem)?1:0);} // simple ending tolerance
    if(s==0){all=false;break;}
    score+=s;
   }
   if(title.contains(q))score+=20;
   if(all&&score>0)hits.add(new Hit(a,score,snippet(a,words)));
  }
  Collections.sort(hits);return hits;
 }
 static boolean starts(String text,String w){
  for(int i=text.indexOf(w);i>=0;i=text.indexOf(w,i+1))if(i==0||!Character.isLetterOrDigit(text.charAt(i-1)))return true;
  return false;
 }
 /** One short line for lists: the first sentence of the first text, at most ~80 characters. */
 static String summary(Article a){
  for(Block b:a.blocks){
   if(b.kind==LINK)continue;String t=b.text;int dot=t.indexOf(". ");if(dot>20)t=t.substring(0,dot+1);
   if(t.length()>80){int cut=t.lastIndexOf(' ',78);t=t.substring(0,cut>40?cut:78)+"…";}
   return t;
  }
  return "";
 }
 /** The sentence-sized piece of text around the first matching word. */
 static String snippet(Article a,String[] words){
  for(Block b:a.blocks){
   if(b.kind==LINK)continue;String n=norm(b.text);
   for(String w:words){
    if(w.length()<2)continue;int i=n.indexOf(w);if(i<0)continue;
    int from=Math.max(0,i-50),to=Math.min(b.text.length(),i+90);
    while(from>0&&from<i&&b.text.charAt(from)!=' ')from++;
    return (from>0?"…":"")+b.text.substring(from,to).trim()+(to<b.text.length()?"…":"");
   }
  }
  for(Block b:a.blocks)if(b.kind!=LINK)return b.text.length()>140?b.text.substring(0,140)+"…":b.text;
  return "";
 }
}
