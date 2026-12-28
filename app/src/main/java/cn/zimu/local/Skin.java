package cn.zimu.local;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.util.function.IntConsumer;

/** The controls keep actual labelled Android children for accessibility and keyboard navigation. */
final class Skin {
    static final int INK=0xFF392D20, SUB=0xFF756750, GREEN=0xFF4D6934, WHITE=0xFFFFFEFA;
    static final PathInterpolator EASE=new PathInterpolator(.22f,.77f,.25f,1);
    static int dip(Context c,float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable shape(Context c,int color,int radius,int line){
        GradientDrawable s=new GradientDrawable();s.setColor(color);s.setCornerRadius(dip(c,radius));
        if(line!=0)s.setStroke(Math.max(1,dip(c,.7f)),line);
        return s;
    }
    static void accessible(View v,boolean radio){
        v.setFocusable(true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo n){
                super.onInitializeAccessibilityNodeInfo(host,n);
                n.setClassName(radio?"android.widget.RadioButton":"android.widget.Button");
                if(radio){n.setCheckable(true);n.setChecked(host.isSelected());}
            }
        });
    }
    static TextView text(Context c,String str,int sp,int color,boolean bold){
        TextView v=new TextView(c);v.setText(str);v.setTextColor(color);v.setTextSize(sp);
        v.setIncludeFontPadding(false);v.setLineSpacing(dip(c,2),1);
        if(bold){v.setTypeface(Typeface.DEFAULT_BOLD);}
        return v;
    }
    static void fit(TextView v,int small,int large){
        v.setMaxLines(1);v.setAutoSizeTextTypeUniformWithConfiguration(small,large,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }
    static void animatePress(View v){
        v.setOnTouchListener((host,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN)host.animate().scaleX(.957f).scaleY(.957f).setDuration(95).start();
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)
                host.animate().scaleX(1).scaleY(1).setDuration(210).setInterpolator(EASE).start();
            return false;
        });
    }
    private static final android.animation.ArgbEvaluator BLEND=new android.animation.ArgbEvaluator();
    static int blend(int a,int b,float t){return (int)BLEND.evaluate(t,a,b);}
    static void round(Canvas c,Paint p,RectF rect,float radius,int from,int to){
        p.setAlpha(255);p.setShader(new LinearGradient(0,rect.top,0,rect.bottom,from,to,Shader.TileMode.CLAMP));
        c.drawRoundRect(rect,radius,radius,p);p.setShader(null);
    }
    static void line(Canvas c,Paint p,RectF rect,float radius,float stroke,int color){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(stroke);p.setColor(color);
        c.drawRoundRect(rect,radius,radius,p);p.setStyle(Paint.Style.FILL);
    }
    static final class Banner extends View {
        final Paint p=new Paint(3);
        final Bitmap face;
        final float u;
        Banner(Context c){
            super(c);u=getResources().getDisplayMetrics().density;
            face=((BitmapDrawable)c.getDrawable(R.drawable.naiwa)).getBitmap();
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        private void sparkle(Canvas c,float x,float y,float r,int color){
            Path a=new Path();a.moveTo(x,y-r);
            a.quadTo(x+.14f*r,y-.15f*r,x+r,y);a.quadTo(x+.15f*r,y+.1f*r,x,y+r);
            a.quadTo(x-.18f*r,y+.13f*r,x-r,y);a.quadTo(x-.13f*r,y-.12f*r,x,y-r);
            p.setColor(color);c.drawPath(a,p);
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),x=w*.733f;
            float sz=Math.min(w*.605f,h*1.46f),top=Math.max(7*u,h-sz*.745f);
            p.setColor(0x50FFFFFF);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.3f*u);
            p.setShader(new LinearGradient(0,h*.02f,0,h*.27f,0x00FFFFFF,0x88FFFFFF,Shader.TileMode.CLAMP));
            p.setAlpha(255);c.drawCircle(x,h*.74f,sz*.53f,p);c.drawCircle(x,h*.74f,sz*.6f,p);p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            sparkle(c,w*.491f,h*.29f,8*u,0xFFFFB62B);sparkle(c,w*.446f,h*.39f,4*u,0xFFF2A136);
            sparkle(c,w*.976f,h*.13f,7*u,0xFFFFFFFF);
            p.setColor(0xFF94B64C);p.setStrokeWidth(3.3f*u);p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(w*.950f,h*.54f,w*.973f,h*.495f,p);
            c.drawLine(w*.957f,h*.59f,w*.983f,h*.59f,p);
            Path hem=new Path(); hem.moveTo(0,0);hem.lineTo(w,0);hem.lineTo(w,h-41*u);
            hem.quadTo(w-4*u,h-4*u,w-29*u,h-2*u);hem.lineTo(0,h);hem.close();
            c.save();c.clipPath(hem);
            p.setColor(Color.WHITE);c.drawBitmap(face,null,new RectF(x-sz*.5f,top,x+sz*.5f,top+sz),p);
            c.restore();
        }
    }

    /** Glass track. A horizontal pan moves the highlight under the fingertip. */
    static final class Lens extends LinearLayout {
        final boolean large,quality;final float u;
        final TextView[] labels;final IntConsumer change;
        final Paint paint=new Paint(3);float pos,down,sy;boolean pan,locked;int selected=-1;
        ValueAnimator anim;
        Lens(Context c,boolean modes,String a,String b,IntConsumer choose){
            this(c,modes,new String[]{a,b},choose);
        }
        Lens(Context c,boolean modes,String[] names,IntConsumer choose){
            super(c);large=modes;change=choose;u=getResources().getDisplayMetrics().density;
            labels=new TextView[names.length];quality=names.length==3;
            setOrientation(HORIZONTAL);setGravity(Gravity.CENTER);setWillNotDraw(false);
            int pad=dip(c,modes?5:4);setPadding(pad,pad,pad,pad);
            setMinimumHeight(dip(c,modes?61:52));
            for(int i=0;i<labels.length;i++){
                final int k=i;
                TextView v=labels[i]=text(c,names[i],modes?16:15,INK,true);
                v.setGravity(Gravity.CENTER);fit(v,modes?13:quality?11:12,modes?17:quality?15:16);
                if(modes){
                    v.setCompoundDrawablesRelativeWithIntrinsicBounds(i==0?R.drawable.wave:R.drawable.folder_small,0,0,0);
                    v.setCompoundDrawablePadding(dip(c,7));
                    LinearLayout wrap=new LinearLayout(c);wrap.setGravity(Gravity.CENTER);
                    wrap.addView(v,new LayoutParams(-2,-2));
                    wrap.setOnClickListener(x->select(k));accessible(wrap,true);
                    addView(wrap,new LayoutParams(0,-1,1));
                }else{
                    v.setOnClickListener(x->select(k));accessible(v,true);
                    addView(v,new LayoutParams(0,-1,1));
                }
            }
        }
        void setLocked(boolean value){
            if(locked==value)return;
            locked=value;
            if(locked&&pan){pan=false;slide(selected);}
            setEnabled(!locked);setAlpha(locked?.68f:1f);
            for(int i=0;i<labels.length;i++)getChildAt(i).setEnabled(!locked);
        }
        void select(int k){
            if(locked)return;
            int prev=selected;
            if(k!=selected){performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);change.accept(k);}
            if(selected==prev&&(k!=selected||(pan&&Math.abs(k-pos)>.008f)))slide(selected);
        }
        void setIndex(int which){
            if(which==selected)return;
            int prev=selected;selected=which;
            for(int i=0;i<labels.length;i++)getChildAt(i).setSelected(i==which);
            if(prev<0||getWidth()==0){pos=which;tints();invalidate();}else slide(which);
        }
        private void tints(){
            for(int j=0;j<labels.length;j++){
                int color=blend(quality?0xFF354B16:INK,quality?SUB:0xFF806F55,Math.min(1,Math.abs(pos-j)));
                labels[j].setTextColor(color);
                if(large)labels[j].setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(color));
            }
        }
        void slide(int to){
            if(anim!=null)anim.cancel();
            anim=ValueAnimator.ofFloat(pos,to);anim.setDuration(large?350:275);anim.setInterpolator(EASE);
            anim.addUpdateListener(v->{pos=(float)v.getAnimatedValue();tints();invalidate();});anim.start();
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e){
            if(locked)return false;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){down=e.getX();sy=e.getY();pan=false;}
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(e.getX()-down)>6*u&&Math.abs(e.getX()-down)>Math.abs(e.getY()-sy)){
                pan=true;getParent().requestDisallowInterceptTouchEvent(true);
                if(anim!=null)anim.cancel();return true;
            }
            return false;
        }
        private float indexAt(float x){
            int pad=getPaddingLeft();
            float raw=(x-pad)*labels.length/Math.max(1,getWidth()-2*pad)-.5f;
            return Math.max(0,Math.min(labels.length-1,raw));
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(locked)return false;
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_MOVE&&pan){
                pos=indexAt(e.getX());tints();invalidate();
            }else if(action==MotionEvent.ACTION_UP){select(Math.round(indexAt(e.getX())));pan=false;}
            else if(action==MotionEvent.ACTION_CANCEL){slide(selected);pan=false;}
            return true;
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),pad=getPaddingLeft(),r=h/2;
            RectF rail=new RectF(1,1,w-1,h-1);
            round(c,paint,rail,r,large?0xFFFFFBEF:0xFFF0EBDD,large?0xFFEFE5CE:0xFFF6F2E9);
            line(c,paint,rail,r,1.1f*u,large?0xFFFDFBF5:0x11000000);
            float span=(w-2*pad)/labels.length, p=pos;
            float stretch=span*.12f*Math.abs((float)Math.sin(Math.PI*p));
            RectF pill=new RectF(pad+span*p-stretch,pad, pad+span*(1+p)+stretch,h-pad);
            float cr=pill.height()/2;
            paint.setColor(0x261F1507);pill.offset(0,u*1.7f);c.drawRoundRect(pill,cr,cr,paint);pill.offset(0,-1.7f*u);
            round(c,paint,pill,cr,large?0xFFFFE990:quality?0xFFF1FBD5:0xFFFFFFFF,
                    large?0xFFFFC836:quality?0xFFCDE790:0xFFFFFEF8);
            line(c,paint,pill,cr,u*1.2f,large?0xFFFFF0B8:quality?0xFFF4FCE4:0xFFFFFFFF);
            pill.inset(u*2,u*2);pill.bottom=pill.top+pill.height()*.48f;
            round(c,paint,pill,cr,large?0x75FFFFFF:0x35FFFFFF,0x00FFFFFF);
        }
    }

    /** Expanding radio tiles use a single transparent sprite sheet. */
    static final class Source extends LinearLayout {
        final Tile[] tiles=new Tile[3];
        final Bitmap art;int selected=-1;ValueAnimator anim;
        Source(Context c,IntConsumer choose,boolean compact){
            super(c);setOrientation(HORIZONTAL);
            art=((BitmapDrawable)c.getDrawable(R.drawable.choices)).getBitmap();
            String[] names={"手机声音","屏幕文字","麦克风"};
            for(int i=0;i<3;i++){
                int k=i;
                Tile tile=tiles[i]=new Tile(c,i,names[i],art,compact);
                LayoutParams params=new LayoutParams(0,dip(c,compact?88:101),1);
                params.leftMargin=i==0?0:dip(c,8);addView(tile,params);
                tile.setOnClickListener(v->{if(k!=selected){performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);choose.accept(k);}});
                accessible(tile,true);
            }
        }
        void setIndex(int i){
            if(selected==i)return;
            if(anim!=null)anim.cancel();
            boolean snap=selected<0||getWidth()==0;
            selected=i;
            float[] base=new float[3];
            for(int k=0;k<3;k++){
                tiles[k].setSelected(k==i);
                base[k]=tiles[k].amount;
            }
            if(snap){for(int k=0;k<3;k++)tiles[k].amount(k==i?1:0);return;}
            anim=ValueAnimator.ofFloat(0,1);anim.setDuration(320);anim.setInterpolator(EASE);
            anim.addUpdateListener(v->{
                float t=(float)v.getAnimatedValue();
                for(int k=0;k<3;k++)tiles[k].amount(base[k]+((k==i?1:0)-base[k])*t);
            });anim.start();
        }
    }
    // Native Material theme, API 29+. Canvas draws all tints without an AppCompat theme.
    @android.annotation.SuppressLint("AppCompatCustomView")
    static final class Tile extends TextView {
        final Paint p=new Paint(3);final Bitmap bitmap;final int index;
        final float u;float amount;
        static final int[] FILLS={0xFFFFEAAD,0xFFE9F5CE,0xFFFFE1CE};
        static final int[] STROKES={0xFFF4BA2A,0xFF98BC4F,0xFFF39759};
        Tile(Context c,int i,String name,Bitmap art,boolean compact){
            super(c);u=getResources().getDisplayMetrics().density;index=i;bitmap=art;
            setGravity(Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
            setIncludeFontPadding(false);setText(name);setTypeface(Typeface.DEFAULT_BOLD);
            setPadding(dip(c,2),0,dip(c,2),dip(c,compact?10:14));fit(this,11,14);
            animatePress(this);
        }
        void amount(float amt){
            amount=amt;
            setTextColor(blend(0xFF736A5A,INK,amt));
            ((LinearLayout.LayoutParams)getLayoutParams()).weight=1+.32f*amt;
            requestLayout();invalidate();
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();
            RectF bounds=new RectF(u,u,w-u,h-u);
            float cr=u*19;
            round(c,p,bounds,cr,blend(0xFFFAF8F3,0xFFFFFCF1,amount),blend(0xFFF6F3EC,FILLS[index],amount));
            line(c,p,bounds,cr,u*(1+.5f*amount),blend(0xFFEFEADF,STROKES[index],amount));
            float size=h*(.575f+.062f*amount);
            float top=(h*.72f-size)/2+u*1.5f;
            int d=bitmap.getWidth()/3;
            p.setColor(Color.WHITE);
            c.drawBitmap(bitmap,new Rect(index*d,0,(index+1)*d,bitmap.getHeight()),
                new RectF((w-size)/2,top,(w+size)/2,top+size),p);
            if(amount>.01f){
                float x=w-u*15,y=u*15;
                p.setColor(INK);c.drawCircle(x,y,u*8*amount,p);
                p.setColor(Color.WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(u*1.5f);
                p.setStrokeCap(Paint.Cap.ROUND);p.setAlpha((int)(255*amount));
                Path check=new Path();check.moveTo(x-u*3,y);check.lineTo(x-u*.8f,y+u*2.2f);check.lineTo(x+u*3.5f,y-u*2.4f);
                c.drawPath(check,p);p.setStyle(Paint.Style.FILL);p.setAlpha(255);
            }
            super.onDraw(c);
        }
    }

    // Native Material theme, API 29+. Canvas draws all tints without an AppCompat theme.
    @android.annotation.SuppressLint("AppCompatCustomView")
    static final class Action extends TextView {
        final float u;
        final Paint p=new Paint(3);
        float light,x,y;boolean stop;ValueAnimator anim;
        Action(Context c){
            super(c);u=getResources().getDisplayMetrics().density;
            setTextColor(0xFFFFF7E5);setTextSize(17);setTypeface(Typeface.DEFAULT_BOLD);
            setGravity(Gravity.CENTER);setMinHeight(dip(c,62));setPadding(0,0,0,dip(c,3));
            setFocusable(true);accessible(this,false);
        }
        void style(boolean halt,boolean enabled){
            stop=halt;setEnabled(enabled);invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!isEnabled())return false;
            x=e.getX();y=e.getY();
            int a=e.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
                if(anim!=null)anim.cancel();boolean press=a==MotionEvent.ACTION_DOWN;
                anim=ValueAnimator.ofFloat(light,press?1:0);
                anim.setDuration(press?120:330);anim.addUpdateListener(t->{light=(float)t.getAnimatedValue();invalidate();});
                anim.start();
                animate().scaleX(press?.978f:1).scaleY(press?.97f:1).setDuration(press?110:230).setInterpolator(EASE).start();
            }
            invalidate();
            return super.onTouchEvent(e);
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight()-3*u,r=h/2;
            RectF b=new RectF(0,0,w,h);
            p.setColor(stop?0xFFC2806B:0xFFC5AF89);c.drawRoundRect(0,2*u,w,h+2*u,r,r,p);
            round(c,p,b,r,!isEnabled()?0xFFAE9F89:stop?0xFFAD4E3C:0xFF514331,!isEnabled()?0xFF867968:stop?0xFF8E3027:0xFF302719);
            if(light>.001f){
                p.setShader(new RadialGradient(x,y,115*u,0xB9FFBF50,0x00FFB347,Shader.TileMode.CLAMP));
                p.setAlpha((int)(light*235));c.drawRoundRect(b,r,r,p);p.setShader(null);p.setAlpha(255);
            }
            float cx=(w-getPaint().measureText(getText().toString()))/2-u*24;
            if(cx>14*u){
                p.setColor(stop?WHITE:0xFFFFD460);
                c.drawCircle(cx,h/2,11*u,p);
                p.setColor(INK);
                if(stop)c.drawRoundRect(cx-4*u,h/2-4*u,cx+4*u,h/2+4*u,u,u,p);
                else{
                    Path path=new Path();path.moveTo(cx-2.6f*u,h/2-5*u);path.lineTo(cx+5.4f*u,h/2);path.lineTo(cx-2.6f*u,h/2+5*u);path.close();c.drawPath(path,p);
                }
                c.save();c.translate(12*u,0);super.onDraw(c);c.restore();
            }else super.onDraw(c);
        }
    }
}
