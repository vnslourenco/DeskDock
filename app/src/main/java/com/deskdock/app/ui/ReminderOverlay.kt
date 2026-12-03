package com.deskdock.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import com.deskdock.app.data.QuickNote
import com.deskdock.app.util.ReminderCategory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

/** A single, centered landscape alert; no default Android button chrome. */
class ReminderOverlay(
    context:Context,note:QuickNote,accentIndex:Int,animations:Boolean,
    onComplete:()->Unit,onSnooze:()->Unit,onDismiss:()->Unit
):FrameLayout(context){
    private val category=ReminderCategory.from(note.category)
    private val accent=when(category){
        ReminderCategory.MEDICINE->Color.rgb(191,171,249)
        ReminderCategory.WATER->Color.rgb(125,189,250)
        ReminderCategory.TASK->Color.rgb(150,180,240)
        ReminderCategory.MEETING->Color.rgb(244,195,118)
        ReminderCategory.BREAK->Color.rgb(246,164,145)
        else->listOf(Color.rgb(148,180,220),Color.rgb(115,170,255),Color.rgb(244,195,118),Color.rgb(191,171,249),Color.rgb(246,164,145),Color.rgb(202,211,222)).getOrElse(accentIndex){Color.rgb(148,180,220)}
    }
    private val white=Color.rgb(237,243,252)
    private val muted=Color.rgb(170,187,208)
    private val compact=resources.configuration.screenHeightDp<390
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private fun shape(fill:Int,r:Int,stroke:Int=Color.TRANSPARENT)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(r).toFloat();if(stroke!=Color.TRANSPARENT)setStroke(dp(1),stroke)}
    private fun txt(s:String,size:Float,color:Int,bold:Boolean=false)=TextView(context).apply{
        text=s;textSize=size;setTextColor(color);includeFontPadding=false
        typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        gravity=Gravity.CENTER_VERTICAL;breakStrategy=1
    }
    private fun action(text:String,style:Int,onClick:()->Unit)=TextView(context).apply{
        this.text=text;textSize=if(compact)14f else 16f;gravity=Gravity.CENTER;includeFontPadding=false
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        setTextColor(if(style==0)Color.rgb(12,20,33) else white)
        val fill=when(style){0->accent;1->Color.rgb(37,49,65);else->Color.TRANSPARENT}
        val base=shape(fill,10,if(style==2)Color.rgb(76,91,113) else Color.TRANSPARENT)
        background=RippleDrawable(ColorStateList.valueOf(if(style==0)0x28000000 else 0x33ffffff),base,shape(Color.WHITE,10))
        minHeight=dp(if(compact)44 else 50);setPadding(dp(8),dp(4),dp(8),dp(4))
        isClickable=true;isFocusable=true;setOnClickListener{onClick()}
    }
    init{
        elevation=dp(40).toFloat();isClickable=true
        setBackgroundColor(Color.argb(235,5,10,17))
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
        val card=LinearLayout(context).apply{
            orientation=LinearLayout.VERTICAL
            background=shape(Color.rgb(18,27,40),20,Color.rgb(57,74,96))
            setPadding(dp(if(compact)22 else 30),dp(if(compact)14 else 22),dp(if(compact)22 else 30),dp(if(compact)14 else 22))
            elevation=dp(8).toFloat()
        }
        val header=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
        val symbol=CategoryIcon(context,category,accent)
        symbol.background=shape(Color.rgb(34,45,62),14)
        header.addView(symbol,LinearLayout.LayoutParams(dp(if(compact)48 else 58),dp(if(compact)48 else 58)))
        val titles=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(14),0,dp(8),0)}
        titles.addView(txt("LEMBRETE  /  "+category.label.uppercase(Locale("pt","BR")),if(compact)12f else 13f,accent,true).apply{letterSpacing=.075f})
        titles.addView(txt("Atenção programada",if(compact)15f else 17f,muted),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        header.addView(titles,LinearLayout.LayoutParams(0,-2,1f))
        val date=Instant.ofEpochMilli(note.pendingAt).atZone(ZoneId.systemDefault())
        val stamp=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.END}
        stamp.addView(txt(date.format(DateTimeFormatter.ofPattern("HH:mm")),if(compact)24f else 30f,white,true).apply{gravity=Gravity.END})
        stamp.addView(txt(date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),12f,muted).apply{gravity=Gravity.END})
        header.addView(stamp,LinearLayout.LayoutParams(-2,-2))
        card.addView(header)
        card.addView(View(context).apply{setBackgroundColor(Color.rgb(52,66,86))},LinearLayout.LayoutParams(-1,dp(1)).apply{topMargin=dp(12)})
        val message=txt(note.text,if(note.text.length<=80){if(compact)29f else 34f}else if(note.text.length<=200)25f else 20f,white,true).apply{
            gravity=Gravity.CENTER_VERTICAL;setPadding(dp(3),dp(10),dp(3),dp(10));setLineSpacing(dp(4).toFloat(),1f)
        }
        val scroll=ScrollView(context).apply{
            isFillViewport=true;isVerticalScrollBarEnabled=true;isScrollbarFadingEnabled=false
            addView(message,LayoutParams(-1,-2))
        }
        card.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val actions=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
        actions.addView(action("Concluir",0,onComplete),LinearLayout.LayoutParams(0,-2,1.05f).apply{marginEnd=dp(9)})
        actions.addView(action("Adiar 10 min",1,onSnooze),LinearLayout.LayoutParams(0,-2,1.15f).apply{marginEnd=dp(9)})
        actions.addView(action("Dispensar",2,onDismiss),LinearLayout.LayoutParams(0,-2,1f))
        card.addView(actions)
        addView(card,LayoutParams(-1,-1,Gravity.CENTER))
        // Size relative to the actual window, including landscape cutouts.
        addOnLayoutChangeListener{_,l,t,r,b,ol,ot,or,ob->
            if(r-l!=or-ol || b-t!=ob-ot){
                val w=(r-l);val h=(b-t)
                if(w>0 && h>0){
                    val width=min(dp(760),(w-dp(32)).coerceAtLeast(1))
                    val height=min(dp(370),(h-dp(if(compact)22 else 34)).coerceAtLeast(1))
                    card.layoutParams=LayoutParams(width,height,Gravity.CENTER)
                }
            }
        }
        if(animations){
            card.alpha=0f;card.translationY=dp(10).toFloat()
            card.animate().alpha(1f).translationY(0f).setDuration(200L).start()
        }
    }
}
private class CategoryIcon(context:Context,private val category:ReminderCategory,private val tint:Int):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=tint;style=Paint.Style.STROKE;strokeWidth=1.8f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        val unit=min(width,height)/40f
        canvas.save();canvas.translate(width/2f,height/2f);canvas.scale(unit,unit);canvas.translate(-12f,-12f)
        fun line(x:Float,y:Float,a:Float,b:Float)=canvas.drawLine(x,y,a,b,paint)
        when(category){
            ReminderCategory.MEDICINE->{canvas.save();canvas.rotate(-45f,12f,12f);canvas.drawRoundRect(3f,7f,21f,17f,5f,5f,paint);line(12f,7f,12f,17f);canvas.restore()}
            ReminderCategory.WATER->{val p=Path().apply{moveTo(12f,2f);cubicTo(9f,7f,4f,11f,4f,16f);cubicTo(4f,25f,20f,25f,20f,16f);cubicTo(20f,11f,15f,7f,12f,2f);close()};canvas.drawPath(p,paint)}
            ReminderCategory.TASK->{canvas.drawRoundRect(4f,3f,20f,21f,2f,2f,paint);val p=Path().apply{moveTo(7f,12f);lineTo(10f,15f);lineTo(17f,8f)};canvas.drawPath(p,paint)}
            ReminderCategory.MEETING->{canvas.drawRoundRect(3f,5f,21f,21f,2f,2f,paint);line(7f,3f,7f,8f);line(17f,3f,17f,8f);line(3f,11f,21f,11f);line(8f,16f,15f,16f)}
            ReminderCategory.BREAK->{canvas.drawRoundRect(5f,4f,9f,20f,1f,1f,paint);canvas.drawRoundRect(15f,4f,19f,20f,1f,1f,paint)}
            ReminderCategory.GENERAL->{val p=Path().apply{moveTo(5f,17f);lineTo(7f,14f);lineTo(7f,9f);cubicTo(7f,2f,17f,2f,17f,9f);lineTo(17f,14f);lineTo(19f,17f);close()};canvas.drawPath(p,paint);canvas.drawArc(9f,17f,15f,22f,0f,180f,false,paint);line(12f,2f,12f,4f)}
        }
        canvas.restore()
    }
}
