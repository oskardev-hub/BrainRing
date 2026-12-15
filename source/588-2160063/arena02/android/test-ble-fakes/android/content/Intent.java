package android.content;public class Intent{public int state;public Intent(int s){state=s;}public int getIntExtra(String n,int fallback){return state;}}
