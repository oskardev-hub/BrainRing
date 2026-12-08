package com.quizbuzzer.kolyademo;
import android.app.Dialog;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
/**
 * «Довідка»: the offline knowledge base (Settings → «?»). Home with popular
 * topics and categories, category lists, articles with steps, tips and
 * warnings, cross-links, and instant search with highlighted matches.
 * Content: assets/help/uk.txt, parsed by KnowledgeBase.
 */
final class HelpScreen {
 static KnowledgeBase cached;
 final MainActivity host;final KnowledgeBase kb;
 Dialog dialog;LinearLayout content;ScrollView scroll;EditText search;TextView back,title;
 final ArrayDeque<Runnable> stack=new ArrayDeque<>();Runnable current;

 private HelpScreen(MainActivity h,KnowledgeBase k){host=h;kb=k;}

 static KnowledgeBase load(MainActivity h){
  if(cached!=null)return cached;
  try(InputStream in=h.getAssets().open("help/uk.txt")){
   ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)out.write(b,0,n);
   cached=KnowledgeBase.parse(new String(out.toByteArray(),StandardCharsets.UTF_8));
  }catch(Exception e){cached=null;}
  return cached;
 }
 static HelpScreen show(MainActivity h){return show(h,null);}
 /** Opens the help, optionally straight at one article. */
 static HelpScreen show(MainActivity h,String article){
  KnowledgeBase k=load(h);
  if(k==null){h.toast("Довідка недоступна");return null;}
  HelpScreen s=new HelpScreen(h,k);s.build();
  KnowledgeBase.Article a=article==null?null:k.find(article);
  if(a!=null)s.go(()->s.article(a));
  return s;
 }

 void build(){
  dialog=new Dialog(host,android.R.style.Theme_Material_NoActionBar);
  Window w=dialog.getWindow();
  if(w!=null){
   w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
   w.setStatusBarColor(UiPalette.BG);w.setNavigationBarColor(UiPalette.BG);
   w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(UiPalette.BG));
   w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
  }
  LinearLayout root=host.col();root.setPadding(host.dp(16),host.dp(10),host.dp(16),0);
  LinearLayout bar=host.row();bar.setMinimumHeight(host.dp(52));
  back=host.text("‹",30,host.INK);back.setGravity(Gravity.CENTER);back.setContentDescription("Назад");
  back.setOnClickListener(v->up());Motion.press(back);
  bar.addView(back,new LinearLayout.LayoutParams(host.dp(44),host.dp(48)));
  title=host.text("Довідка",20,host.INK);host.bold(title);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
  bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  TextView close=host.text("Готово",15,host.ACC);host.bold(close);close.setPadding(host.dp(12),host.dp(12),host.dp(4),host.dp(12));
  close.setOnClickListener(v->dialog.dismiss());Motion.press(close);bar.addView(close);
  root.addView(bar);
  search=new EditText(host);
  search.setHint("Пошук: кнопка, Wi‑Fi, заряд, табло…");search.setHintTextColor(0xff8c9188);search.setTextColor(host.INK);search.setTextSize(16);
  search.setSingleLine(true);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
  search.setBackground(host.shape(UiPalette.SURFACE,16,UiPalette.LINE));
  search.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));search.setMinHeight(host.dp(50));
  search.setContentDescription("Пошук у довідці");
  search.addTextChangedListener(new TextWatcher(){
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
   public void afterTextChanged(Editable e){render();}
  });
  search.setOnEditorActionListener((v,id,e)->{if(id==EditorInfo.IME_ACTION_SEARCH){hideKeyboard();return true;}return false;});
  LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.bottomMargin=host.dp(8);root.addView(search,sp);
  scroll=new ScrollView(host);scroll.setClipToPadding(false);scroll.setPadding(0,host.dp(4),0,host.dp(32));
  content=host.col();scroll.addView(content);
  root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  dialog.setContentView(root);
  dialog.setOnKeyListener((d,key,e)->{
   if(key!=KeyEvent.KEYCODE_BACK)return false;
   if(e.getAction()==KeyEvent.ACTION_UP)up();
   return true;
  });
  current=this::home;
  dialog.show();render();
 }
 void hideKeyboard(){InputMethodManager m=(InputMethodManager)host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);if(m!=null)m.hideSoftInputFromWindow(search.getWindowToken(),0);search.clearFocus();}
 void go(Runnable page){stack.push(current);current=page;if(search.length()>0)search.setText("");else render();scroll.scrollTo(0,0);}
 void up(){
  if(search.length()>0){search.setText("");return;}
  if(stack.isEmpty()){dialog.dismiss();return;}
  current=stack.pop();render();
 }
 void render(){
  content.removeAllViews();
  String q=search.getText().toString().trim();
  if(q.length()>=2)results(q);else current.run();
  back.setVisibility(stack.isEmpty()&&q.length()<2?View.INVISIBLE:View.VISIBLE);
 }

 // ------------------------------------------------------------------ pages
 void home(){
  title.setText("Довідка");
  LinearLayout hero=host.card();
  TextView h=host.text("Усе про Bible Arena",22,host.INK);host.bold(h);hero.addView(h);host.gap(hero,6);
  hero.addView(host.text(kb.size()+" статей · працює без інтернету · відповідає цій версії застосунку",13,host.MUTED));
  host.gap(hero,14);
  TextView ph=host.text("Часто шукають",13,host.ACC);host.bold(ph);hero.addView(ph);host.gap(hero,4);
  for(String t:KnowledgeBase.POPULAR){final KnowledgeBase.Article a=kb.find(t);if(a!=null)host.actionRow(hero,a.category.icon,a.title,"",v->go(()->article(a)));}
  content.addView(hero);host.gap(content,14);
  section("Розділи");
  LinearLayout list=host.card();
  for(int i=0;i<kb.categories.size();i++){
   final KnowledgeBase.Category c=kb.categories.get(i);
   host.actionRow(list,c.icon,c.title,c.note,v->go(()->category(c)));
   if(i+1<kb.categories.size())host.divider(list);
  }
  content.addView(list);
 }
 void category(KnowledgeBase.Category c){
  title.setText(c.title);
  if(!c.note.isEmpty()){content.addView(host.text(c.note,14,host.MUTED));host.gap(content,12);}
  LinearLayout list=host.card();
  for(int i=0;i<c.articles.size();i++){
   final KnowledgeBase.Article a=c.articles.get(i);
   host.actionRow(list,c.icon,a.title,KnowledgeBase.summary(a),v->go(()->article(a)));
   if(i+1<c.articles.size())host.divider(list);
  }
  content.addView(list);
 }
 void article(KnowledgeBase.Article a){
  title.setText(a.category.title);
  TextView h=host.text(a.title,24,host.INK);host.bold(h);h.setLineSpacing(host.dp(2),1f);content.addView(h);host.gap(content,16);
  int step=0;java.util.ArrayList<KnowledgeBase.Article> links=new java.util.ArrayList<>();
  for(KnowledgeBase.Block b:a.blocks){
   switch(b.kind){
    case KnowledgeBase.BULLET:{LinearLayout r=line("•",host.ACC,b.text);content.addView(r);host.gap(content,8);step=0;break;}
    case KnowledgeBase.STEP:{
     LinearLayout r=host.row();r.setGravity(Gravity.TOP);
     TextView n=host.text(String.valueOf(++step),13,host.ON_ACC);host.bold(n);n.setGravity(Gravity.CENTER);n.setBackground(host.shape(host.ACC,12,0));
     LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(host.dp(24),host.dp(24));np.rightMargin=host.dp(12);r.addView(n,np);
     r.addView(body(b.text),new LinearLayout.LayoutParams(0,-2,1));content.addView(r);host.gap(content,10);break;}
    case KnowledgeBase.TIP:content.addView(callout("Порада",host.ACC,0x1ff5c976,0x55f5c976,b.text));host.gap(content,12);step=0;break;
    case KnowledgeBase.WARNING:content.addView(callout("Обережно",UiPalette.DANGER,0x26ff6b74,0x88ff8a93,b.text));host.gap(content,12);step=0;break;
    case KnowledgeBase.LINK:{KnowledgeBase.Article to=kb.find(b.text);if(to!=null)links.add(to);break;}
    default:content.addView(body(b.text));host.gap(content,12);step=0;
   }
  }
  if(!links.isEmpty()){
   host.gap(content,8);section("Дивіться також");
   LinearLayout list=host.card();
   for(int i=0;i<links.size();i++){final KnowledgeBase.Article to=links.get(i);host.actionRow(list,to.category.icon,to.title,to.category.title,v->go(()->article(to)));if(i+1<links.size())host.divider(list);}
   content.addView(list);
  }
 }
 void results(String q){
  title.setText("Пошук");
  List<KnowledgeBase.Hit> hits=kb.search(q);
  if(hits.isEmpty()){
   LinearLayout box=host.card();
   TextView h=host.text("Нічого не знайдено",17,host.INK);host.bold(h);box.addView(h);host.gap(box,6);
   box.addView(host.text("Спробуйте інше слово: «кнопка», «Wi‑Fi», «заряд», «сценарій», «екран».",14,host.MUTED));
   content.addView(box);return;
  }
  content.addView(host.text(hits.size()==1?"1 стаття":hits.size()+" статей",13,host.MUTED));host.gap(content,8);
  LinearLayout list=host.card();
  String[] words=KnowledgeBase.norm(q).split("[\\s,.;:!?()]+");
  for(int i=0;i<hits.size();i++){
   final KnowledgeBase.Article a=hits.get(i).article;
   LinearLayout item=host.col();item.setPadding(0,host.dp(10),0,host.dp(10));item.setMinimumHeight(host.dp(52));
   TextView cat=host.text(a.category.title.toUpperCase(java.util.Locale.ROOT),11,host.MUTED);cat.setLetterSpacing(.08f);item.addView(cat);host.gap(item,3);
   TextView t=host.text("",16,host.INK);host.bold(t);t.setText(mark(a.title,words));item.addView(t);
   String sn=hits.get(i).snippet;
   if(!sn.isEmpty()){host.gap(item,4);TextView s=host.text("",13,host.MUTED);s.setText(mark(sn,words));item.addView(s);}
   item.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1880e3c4),null,host.shape(0xffffffff,12,0)));
   item.setFocusable(true);item.setContentDescription(a.title);
   item.setOnClickListener(v->{hideKeyboard();go(()->article(a));});Motion.press(item);
   list.addView(item);if(i+1<hits.size())host.divider(list);
  }
  content.addView(list);
 }

 // ------------------------------------------------------------------ pieces
 void section(String text){TextView t=host.text(text,14,host.MUTED);host.bold(t);t.setPadding(host.dp(4),0,0,host.dp(8));content.addView(t);}
 TextView body(String text){TextView t=host.text(text,15,host.INK);t.setLineSpacing(host.dp(4),1f);t.setTextIsSelectable(true);return t;}
 LinearLayout line(String mark,int color,String text){
  LinearLayout r=host.row();r.setGravity(Gravity.TOP);
  TextView m=host.text(mark,18,color);m.setGravity(Gravity.CENTER_HORIZONTAL);r.addView(m,new LinearLayout.LayoutParams(host.dp(22),-2));
  r.addView(body(text),new LinearLayout.LayoutParams(0,-2,1));return r;
 }
 LinearLayout callout(String label,int color,int fill,int border,String text){
  LinearLayout box=host.col();box.setPadding(host.dp(14),host.dp(12),host.dp(14),host.dp(12));
  box.setBackground(host.shape(fill,16,border));
  TextView l=host.text(label.toUpperCase(java.util.Locale.ROOT),11,color);host.bold(l);l.setLetterSpacing(.1f);box.addView(l);host.gap(box,6);
  box.addView(body(text));return box;
 }
 /** Highlights the query words (KnowledgeBase.norm keeps string length, so indexes match). */
 CharSequence mark(String text,String[] words){
  SpannableString s=new SpannableString(text);String n=KnowledgeBase.norm(text);
  for(String w:words){
   if(w.length()<2)continue;
   for(int i=n.indexOf(w);i>=0;i=n.indexOf(w,i+w.length())){
    s.setSpan(new ForegroundColorSpan(host.ACC),i,i+w.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    s.setSpan(new StyleSpan(Typeface.BOLD),i,i+w.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
   }
  }
  return s;
 }
}
