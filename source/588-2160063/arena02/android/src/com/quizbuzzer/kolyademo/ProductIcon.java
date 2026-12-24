package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/**
 * Small vector icons drawn at any display density, without external fonts.
 */
public final class ProductIcon extends View {

  static final int TRASH = 8;

  private final Paint p = new Paint(3);
  private final Path path = new Path();

  private final int symbol, color;

  public ProductIcon(Context context, int s, int c) {
    super(context);
    symbol = s;
    color = c;
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);StageTheme theme=StageTheme.of(context);if(theme!=null)theme.track(this);
  }

  protected void onDraw(Canvas original) {
    Canvas c = original;
    c.save();
    c.scale(getWidth() / 24f, getHeight() / 24f);
    StageTheme theme=StageTheme.of(getContext());int ink=theme==null?color:theme.ink(color);p.setColor(ink);
    p.setStrokeWidth(1.7f);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    p.setStyle(Paint.Style.STROKE);
    path.reset();
    switch(symbol) {
      case 0:
        p.setStrokeWidth(2);
        c.drawArc(2.5f,2.5f,21.5f,21.5f,-16,302,false,p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(12,12,5,p);
        break;
      case 1:
        c.drawCircle(9, 7, 3, p);
        c.drawCircle(18, 8, 2.3f, p);
        c.drawArc(2, 12, 16, 24, 180, 180, false, p);
        c.drawArc(14, 14, 23, 23, 200, 150, false, p);
        break;
      case 2:
        for (int i = 0; i < 3; i++) {
          int y = 5 + i * 7;
          c.drawLine(3, y, 21, y, p);
          p.setStyle(Paint.Style.FILL);
          p.setColor(theme==null?0xff141d2d:theme.surface);
          c.drawCircle(i == 1 ? 15 : 8, y, 2.8f, p);
          p.setColor(ink);
          p.setStyle(Paint.Style.STROKE);
          c.drawCircle(i == 1 ? 15 : 8, y, 2.8f, p);
        }
        break;
      case 3:
        c.drawRoundRect(4, 3, 20, 21, 3, 3, p);
        c.drawLine(8, 8, 16, 8, p);
        c.drawLine(8, 12, 16, 12, p);
        c.drawLine(8, 16, 13, 16, p);
        break;
      case 4:
        c.drawCircle(12, 12, 9, p);
        path.moveTo(7, 12);
        path.lineTo(10.5f, 15.5f);
        path.lineTo(17, 9);
        c.drawPath(path, p);
        break;
      case 5: // controller
        c.drawRoundRect(5,5,19,19,2,2,p);c.drawRect(9,9,15,15,p);
        for(int i=8;i<=16;i+=4){c.drawLine(i,2,i,5,p);c.drawLine(i,19,i,22,p);c.drawLine(2,i,5,i,p);c.drawLine(19,i,22,i,p);}break;
      case 6: // phone
        c.drawRoundRect(6,2,18,22,2,2,p);c.drawLine(10,19,14,19,p);break;
      case 7: // wireless button
        c.drawRoundRect(3,8,21,20,3,3,p);c.drawRoundRect(7,4,17,11,3,3,p);break;
      case 9:
        c.drawArc(2,4,22,24,225,90,false,p);c.drawArc(6,9,18,21,225,90,false,p);c.drawArc(10,14,14,18,225,90,false,p);c.drawPoint(12,19,p);break;
      case 10:
        c.drawCircle(12,12,4,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;c.drawLine(12+7*(float)Math.cos(a),12+7*(float)Math.sin(a),12+10*(float)Math.cos(a),12+10*(float)Math.sin(a),p);}break;
      case 11:
        c.drawRoundRect(3,5,21,19,3,3,p);for(int i=6;i<=18;i+=6)c.drawCircle(i,12,1.5f,p);break;
      case 12:
        path.moveTo(3,9);path.lineTo(7,9);path.lineTo(12,4);path.lineTo(12,20);path.lineTo(7,15);path.lineTo(3,15);path.close();c.drawPath(path,p);c.drawArc(10,6,22,18,-55,110,false,p);break;
      case 13:
        c.drawRect(8,8,16,16,p);c.drawLine(12,3,12,8,p);c.drawLine(12,16,12,21,p);c.drawLine(3,12,8,12,p);c.drawLine(16,12,21,12,p);break;
      case 14:
        // A download into a tray distinguishes software updates from reconnect.
        path.moveTo(12,3);path.lineTo(12,14);
        path.moveTo(7.5f,9.5f);path.lineTo(12,14);path.lineTo(16.5f,9.5f);
        path.moveTo(3.5f,15);path.lineTo(3.5f,18);
        path.quadTo(3.5f,20.5f,6,20.5f);path.lineTo(18,20.5f);
        path.quadTo(20.5f,20.5f,20.5f,18);path.lineTo(20.5f,15);
        c.drawPath(path,p);break;
      case 15: // help
        c.drawCircle(12,12,9.5f,p);path.moveTo(9.2f,9.4f);path.cubicTo(9.4f,6.2f,14.8f,6.2f,14.8f,9.4f);path.cubicTo(14.8f,11.6f,12,11.8f,12,14.2f);c.drawPath(path,p);
        p.setStyle(Paint.Style.FILL);c.drawCircle(12,17.4f,1.1f,p);break;
      case 16: // shield
        path.moveTo(12,2.5f);path.lineTo(20,5.5f);path.lineTo(20,11);path.cubicTo(20,16,16.5f,19.5f,12,21.5f);path.cubicTo(7.5f,19.5f,4,16,4,11);path.lineTo(4,5.5f);path.close();c.drawPath(path,p);
        path.reset();path.moveTo(8.5f,12);path.lineTo(11,14.5f);path.lineTo(15.5f,9.5f);c.drawPath(path,p);break;
      case 17: // screen
        c.drawRoundRect(2.5f,4,21.5f,16.5f,2,2,p);c.drawLine(12,16.5f,12,20,p);c.drawLine(8,20,16,20,p);break;
      case 18: // warning
        path.moveTo(12,3);path.lineTo(22,20);path.lineTo(2,20);path.close();c.drawPath(path,p);c.drawLine(12,9.5f,12,14,p);
        p.setStyle(Paint.Style.FILL);c.drawCircle(12,17,1,p);break;
      case 19: // more
        p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++)c.drawCircle(5+i*7,12,1.9f,p);break;
      case 20: // ring lamp: the BrainRing device
        c.drawCircle(12,10,7.5f,p);p.setAlpha(110);c.drawCircle(12,10,4,p);p.setAlpha(255);c.drawLine(9,20.5f,15,20.5f,p);c.drawLine(12,17.5f,12,20.5f,p);break;
      case 21: // chevron right
        path.moveTo(9,5);path.lineTo(16,12);path.lineTo(9,19);c.drawPath(path,p);break;
      case 22: // browser / cast to hall screen
        c.drawRoundRect(2.5f,4,21.5f,17,2.5f,2.5f,p);c.drawLine(2.5f,8,21.5f,8,p);c.drawLine(9,20.5f,15,20.5f,p);break;
      case 23: // skip question
        path.moveTo(5,5);path.lineTo(15,12);path.lineTo(5,19);path.close();
        c.drawPath(path,p);c.drawLine(19,5,19,19,p);break;
      case 24: // edit
        path.moveTo(4,16);path.lineTo(16,4);path.lineTo(20,8);path.lineTo(8,20);
        path.lineTo(4,20);path.close();c.drawPath(path,p);c.drawLine(13,7,17,11,p);break;
      case 25: // stop
        c.drawRoundRect(4,4,20,20,4,4,p);p.setStyle(Paint.Style.FILL);c.drawRoundRect(9,9,15,15,1,1,p);break;
      case 26: // new
        c.drawCircle(12,12,9,p);c.drawLine(8,12,16,12,p);c.drawLine(12,8,12,16,p);break;
      case 27: // disconnect
        c.drawArc(3,3,21,21,-55,290,false,p);c.drawLine(12,2,12,12,p);break;
      case 28: // rejected
        c.drawCircle(12,12,9,p);c.drawLine(8.8f,8.8f,15.2f,15.2f,p);c.drawLine(15.2f,8.8f,8.8f,15.2f,p);break;
      case 30: // repeat
        c.drawArc(4,4,20,20,-20,-290,false,p);path.moveTo(20,4);path.lineTo(20,9.5f);path.lineTo(14.5f,9.5f);c.drawPath(path,p);break;
      case 29: // back
        c.drawLine(4.5f,12,19.5f,12,p);path.moveTo(11,5.5f);path.lineTo(4.5f,12);path.lineTo(11,18.5f);c.drawPath(path,p);break;
      case TRASH:
        c.drawLine(4, 6, 20, 6, p);
        c.drawLine(9, 3, 15, 3, p);
        path.moveTo(6, 6);
        path.lineTo(7, 20);
        path.lineTo(17, 20);
        path.lineTo(18, 6);
        c.drawPath(path, p);
        c.drawLine(10, 10, 10.5f, 16, p);
        c.drawLine(14, 10, 13.5f, 16, p);
        break;
      default:
        c.drawCircle(12, 12, 9, p);
        c.drawLine(12, 7, 12, 13, p);
        c.drawPoint(12, 17, p);
    }
    c.restore();
  }
}
