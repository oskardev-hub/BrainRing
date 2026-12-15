package com.quizbuzzer.kolyademo;
public final class FalseStartDisplayTest {
  public static void main(String[] args) {
    Game g=new Game();
    g.earlyTeam=1;
    GameScreen s=GameScreen.from(g);
    if(!"ФАЛЬСТАРТ".equals(s.title)||!s.hint.contains(g.names[1]))throw new AssertionError("missing false-start UI");
    if(!s.hint.contains("Без штрафу"))throw new AssertionError("incorrect default penalty");
    g.falseStartBlock=true;g.falseStartPoint=true;g.falseStartPenalty=3;
    s=GameScreen.from(g);
    if(!s.hint.contains("Пропуск")||!s.hint.contains("−3"))throw new AssertionError("penalty missing");
    g.earlyTeam=-1;
    if("ФАЛЬСТАРТ".equals(GameScreen.from(g).title))throw new AssertionError("stale alert");
    System.out.println("PASS false-start display text and penalty");
  }
}
