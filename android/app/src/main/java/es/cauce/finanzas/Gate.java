package es.cauce.finanzas;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.Arrays;

/** La pantalla de bloqueo no utiliza la interfaz web ni expone el PIN al puente. */
final class Gate extends ScrollView {
    interface Actions {
        void enter();
        void biometric();
        void verifyOwner();
        boolean supportsBiometric();
    }
    private static final int GREEN=0xFF91F5D7, DIM=0xFFADD1D3, WHITE=0xFFF9FFFE;
    private static final int LOGIN=0, CREATE=1, CONFIRM=2, FIRST=3;
    private final Actions host;
    private final PinStore pins;
    private final TextView title,hint,alternate,bioHint;
    private final LinearLayout pad,dots;
    private final ImageButton fingerprint;
    private final View[] marks=new View[4];
    private final byte[] digits=new byte[4],first=new byte[4];
    private int count=0,stage=FIRST;
    private boolean busy;
    private final Runnable tick=new Runnable(){
        public void run(){
            if(stage!=LOGIN||getVisibility()!=VISIBLE)return;
            long left=pins.waitSeconds();
            if(left>0){hint.setText(Lang.t("Espera")+" · "+left+" s");postDelayed(this,1000);}
            else hint.setText(Lang.t("Introduce tu PIN de 4 cifras"));
        }
    };
    private int dp(int d){return Math.round(getResources().getDisplayMetrics().density*d);}
    private LinearLayout.LayoutParams box(int w,int h,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));lp.topMargin=dp(top);return lp;
    }
    private TextView label(String t,int size,int color,boolean bold){
        TextView v=new TextView(getContext());v.setText(t);v.setTextColor(color);v.setTextSize(size);v.setGravity(Gravity.CENTER);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return v;
    }
    private GradientDrawable shape(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private void action(View v,OnClickListener l){
        v.setClickable(true);v.setFocusable(true);v.setOnClickListener(l);
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x4470F4D6),shape(0x12FFFFFF,22),null));
        v.setFilterTouchesWhenObscured(true);
    }
    Gate(Context c,Actions actions,PinStore store){
        super(c);host=actions;pins=store;setFillViewport(true);setSaveEnabled(false);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff064d4b,0xff0a2b35,0xff101f2a}));
        LinearLayout col=new LinearLayout(c);col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER);
        col.setPadding(dp(18),dp(24),dp(18),dp(20));addView(col,new ScrollView.LayoutParams(-1,-2));
        LinearLayout brand=new LinearLayout(c);brand.setGravity(Gravity.CENTER);
        ImageView logo=new ImageView(c);logo.setImageResource(c.getResources().getIdentifier("ic_cauce","drawable",c.getPackageName()));
        logo.setOutlineProvider(new ViewOutlineProvider(){
            public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(16));}
        });logo.setClipToOutline(true);brand.addView(logo,box(50,50,0));
        TextView name=label("CAUCE",32,WHITE,true);name.setLetterSpacing(-0.04f);name.setPadding(dp(12),0,0,0);
        brand.addView(name);col.addView(brand);
        language=label("",16,WHITE,true);
        action(language,v->{
            android.app.AlertDialog d=new android.app.AlertDialog.Builder(getContext())
             .setTitle(Lang.t("Idioma")).setSingleChoiceItems(Lang.names,Lang.index,(dlg,index)->{
              dlg.dismiss();
              if(index!=Lang.index){Lang.select(getContext(),Lang.codes[index]);refreshLang();}
             }).create();d.setCanceledOnTouchOutside(true);d.show();
        });
        col.addView(language,box(240,44,12));
        title=label("",22,WHITE,true);col.addView(title,box(-1,-2,10));
        hint=label("",14,DIM,false);hint.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        col.addView(hint,box(-1,-2,8));
        dots=new LinearLayout(c);dots.setGravity(Gravity.CENTER);
        for(int i=0;i<4;i++){marks[i]=new View(c);LinearLayout.LayoutParams p=box(14,14,0);p.leftMargin=p.rightMargin=dp(10);dots.addView(marks[i],p);}
        col.addView(dots,box(-1,28,18));
        pad=new LinearLayout(c);pad.setOrientation(LinearLayout.VERTICAL);
        int width=Math.min(310,Math.max(218,(int)(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density)-40));
        col.addView(pad,box(width,-2,14));
        ImageButton bio=new ImageButton(c);fingerprint=bio;
        for(int i=0;i<4;i++){
            LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER);pad.addView(row,box(-1,64,5));
            for(int j=0;j<3;j++){
                final int k=i*3+j+1;View v;
                if(k==10||k==12){
                    ImageButton button=k==10?bio:new ImageButton(c);
                    button.setImageResource(c.getResources().getIdentifier(k==10?"fingerprint":"backspace","drawable",c.getPackageName()));
                    button.setColorFilter(k==10?GREEN:WHITE);
                    button.setContentDescription(k==10?Lang.t("Entrar con huella"):Lang.t("Borrar última cifra"));
                    action(button,x->{if(k==10)host.biometric();else erase();});
                    v=button;
                }else{
                    int number=k==11?0:k;TextView digit=label(String.valueOf(number),25,WHITE,true);
                    action(digit,x->type(number));v=digit;
                }
                LinearLayout.LayoutParams p=box(0,60,0);p.weight=1;p.leftMargin=p.rightMargin=dp(5);row.addView(v,p);
            }
        }
        bioHint=label(Lang.t("Entrar con huella"),15,GREEN,true);action(bioHint,v->host.biometric());
        col.addView(bioHint,box(235,50,16));
        alternate=label("",14,WHITE,true);alternate.setPadding(dp(10),0,dp(10),0);
        action(alternate,v->{if(stage==FIRST||stage==LOGIN)host.verifyOwner();else reset();});
        col.addView(alternate,box(235,48,13));
        refreshLang();
    }
    private void paint(){
        for(int i=0;i<4;i++){GradientDrawable dot=shape(i<count?GREEN:0,12);dot.setStroke(dp(1),i<count?GREEN:DIM);marks[i].setBackground(dot);}
        dots.setContentDescription(count+" / 4");
    }
    private void erase(){if(count>0&&!busy){digits[--count]=0;paint();}}
    void error(String msg){hint.setText(msg);}
    private final TextView language;
    void refreshLang(){
        language.setText(Lang.names[Lang.index]+"   ▾");
        language.setContentDescription(Lang.t("Idioma")+" · "+Lang.names[Lang.index]);
        setLayoutDirection(Lang.index==6?LAYOUT_DIRECTION_RTL:LAYOUT_DIRECTION_LTR);
        pad.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        bioHint.setText(Lang.t("Entrar con huella"));
        fingerprint.setContentDescription(Lang.t("Entrar con huella"));
        refreshDelete(pad); reset();
    }
    void refreshDelete(View x){
        if(x instanceof ImageView && x!=fingerprint)x.setContentDescription(Lang.t("Borrar última cifra"));
        if(x instanceof ViewGroup){ViewGroup g=(ViewGroup)x;for(int n=0;n<g.getChildCount();n++)refreshDelete(g.getChildAt(n));}
    }
    void reset(){setStage(pins.ready()?LOGIN:FIRST);}
    void startSetup(){setStage(CREATE);}
    private void setStage(int s){
        removeCallbacks(tick);busy=false;stage=s;count=0;Arrays.fill(digits,(byte)0);if(s!=CONFIRM)Arrays.fill(first,(byte)0);
        boolean bio=host.supportsBiometric();
        title.setText(s==FIRST?Lang.t("Accede a tus finanzas"):s==LOGIN?Lang.t("Desbloquear Cauce"):s==CREATE?Lang.t("Crea tu PIN"):Lang.t("Confirma tu PIN"));
        hint.setText(s==FIRST?Lang.t("Elige cómo entrar en Cauce"):s==LOGIN?(bio?Lang.t("Introduce tu PIN o pulsa la huella"):Lang.t("Introduce tu PIN de 4 cifras")):s==CREATE?Lang.t("Elige 4 cifras para esta aplicación"):Lang.t("Introduce las mismas 4 cifras"));
        alternate.setText(s==FIRST?Lang.t("Crear PIN de 4 cifras"):s==LOGIN?Lang.t("He olvidado el PIN"):Lang.t("Cancelar"));
        pad.setVisibility(s==FIRST?GONE:VISIBLE);dots.setVisibility(s==FIRST?GONE:VISIBLE);
        bioHint.setVisibility(s==FIRST&&bio?VISIBLE:GONE);fingerprint.setVisibility(s==LOGIN&&bio?VISIBLE:INVISIBLE);
        paint();scrollTo(0,0);if(s==LOGIN&&pins.waitSeconds()>0)tick.run();
    }
    private void type(int n){
        if(busy||stage==FIRST||count>=4||getVisibility()!=VISIBLE)return;
        if(stage==LOGIN&&pins.waitSeconds()>0)return;
        digits[count++]=(byte)n;paint();if(count!=4)return;
        busy=true;
        try{
            if(stage==CREATE){System.arraycopy(digits,0,first,0,4);setStage(CONFIRM);return;}
            if(stage==CONFIRM){
                if(!Arrays.equals(digits,first)){setStage(CREATE);error(Lang.t("No coinciden. Elige de nuevo el PIN."));return;}
                pins.enroll(digits);
            }else if(!pins.verify(digits)){
                reset();if(pins.waitSeconds()==0)error(Lang.t("PIN incorrecto. Inténtalo de nuevo."));return;
            }
            reset();host.enter();
        }catch(Exception e){reset();error(Lang.t("No se pudo validar el PIN. Usa la recuperación."));}
    }
}
