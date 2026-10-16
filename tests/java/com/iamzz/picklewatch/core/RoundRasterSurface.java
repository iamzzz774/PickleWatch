package com.iamzz.picklewatch.core;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import com.iamzz.picklewatch.core.RoundScreen.*;
import com.iamzz.picklewatch.core.RoundGeometry.Box;

/** TEST ONLY raster adapter. Executes the actual production layout/draw code.
 * Host fonts are not Android fonts; the Android preview uses real Paint. */
public final class RoundRasterSurface implements Surface {
    public final BufferedImage image;
    private final Graphics2D graphics;
    private final double density, fontScale;
    private java.awt.Shape priorClip;
    @Override public void clip(Box b) { priorClip=graphics.getClip(); graphics.clip(new Rectangle2D.Double(b.left*density,b.top*density,b.width()*density,b.height()*density)); }
    @Override public void unclip() { graphics.setClip(priorClip); }
    private final Map<String, Bounds> bounds = new HashMap<String, Bounds>();
    public RoundRasterSurface(double width, double height, double density, double fontScale) {
        this.density = density; this.fontScale = fontScale;
        image = new BufferedImage((int) Math.ceil(width * density), (int) Math.ceil(height * density), BufferedImage.TYPE_INT_ARGB);
        graphics = image.createGraphics();
        graphics.setColor(Color.BLACK); graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }
    private Font font(double sp, boolean bold) {
        return new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, 1).deriveFont((float) (sp * density * fontScale));
    }
    @Override public Bounds measure(String text, double sp, boolean bold) {
        String key = sp + ":" + bold + ":" + text;
        if (bounds.containsKey(key)) return bounds.get(key);
        if (text.length()==1 && text.charAt(0)>='\ue000' && text.charAt(0)<='\ue005') return new Bounds(0,-sp,sp,0);
        Font font = font(sp, bold);
        FontRenderContext context = graphics.getFontRenderContext();
        Rectangle2D advance = font.getStringBounds(text, context);
        Rectangle2D ink = font.createGlyphVector(context, text).getVisualBounds();
        LineMetrics fm = font.getLineMetrics(text.isEmpty() ? "Ag国" : text, context);
        Bounds result = new Bounds(Math.min(0, ink.getMinX()) / density,
                Math.min(-fm.getAscent(), ink.getMinY()) / density,
                Math.max(advance.getWidth(), ink.getMaxX()) / density,
                Math.max(fm.getDescent(), ink.getMaxY()) / density);
        bounds.put(key, result); return result;
    }
    @Override public void arc(double cx,double cy,double radius,double start,double sweep,int color) {
        graphics.setColor(new Color(color,true));
        graphics.setStroke(new java.awt.BasicStroke((float)(4*density),java.awt.BasicStroke.CAP_ROUND,java.awt.BasicStroke.JOIN_ROUND));
        graphics.draw(new java.awt.geom.Arc2D.Double((cx-radius)*density,(cy-radius)*density,
            2*radius*density,2*radius*density,-start,-sweep,java.awt.geom.Arc2D.OPEN));
    }
    @Override public void triangle(double x1,double y1,double x2,double y2,double x3,double y3,int color) {
        java.awt.geom.Path2D p=new java.awt.geom.Path2D.Double();
        p.moveTo(x1*density,y1*density);p.lineTo(x2*density,y2*density);p.lineTo(x3*density,y3*density);p.closePath();
        graphics.setColor(new Color(color,true));graphics.fill(p);
    }
    @Override public void rectangle(Box b, int color, double radius) {
        graphics.setColor(new Color(color, true));
        if (radius < 0) graphics.fill(new Ellipse2D.Double(b.left * density, b.top * density, b.width() * density, b.height() * density));
        else graphics.fill(new RoundRectangle2D.Double(b.left * density, b.top * density,
                b.width() * density, b.height() * density, 2 * radius * density, 2 * radius * density));
    }
    @Override public void text(String value, double x, double baseline, double sp, boolean bold, int color) {
        graphics.setColor(new Color(color, true));
        if(value.length()==1 && value.charAt(0)>='\ue000' && value.charAt(0)<='\ue005') {
            int code=value.charAt(0)-'\ue000'; double l=x*density, top=(baseline-sp)*density,u=sp*density;
            java.awt.geom.Path2D.Double icon=new java.awt.geom.Path2D.Double();
            if(code/2==0) { icon.moveTo(l+u*.6,top);icon.lineTo(l+u*.15,top+u*.55);icon.lineTo(l+u*.45,top+u*.55);icon.lineTo(l+u*.3,top+u);icon.lineTo(l+u*.85,top+u*.4);icon.lineTo(l+u*.55,top+u*.4);icon.closePath(); }
            else if(code/2==1) {icon.append(new Ellipse2D.Double(l+u*.05,top+u*.2,u*.9,u*.6),false);icon.append(new Ellipse2D.Double(l+u*.25,top,u*.5,u),false);}
            else {icon.moveTo(l+u*.5,top+u*.95);icon.curveTo(l-u*.2,top+u*.35,l+u*.1,top-u*.1,l+u*.5,top+u*.25);icon.curveTo(l+u*.9,top-u*.1,l+u*1.2,top+u*.35,l+u*.5,top+u*.95);}
            graphics.setStroke(new java.awt.BasicStroke((float)density));if((code&1)==1)graphics.fill(icon);else graphics.draw(icon);return;
        }
        graphics.setFont(font(sp, bold));
        graphics.drawString(value, (float) (x * density), (float) (baseline * density));
    }
    @Override public void progress(Box b, double fraction, int color) {
        graphics.setColor(new Color(color, true));
        graphics.setStroke(new java.awt.BasicStroke((float) (density * 3)));
        java.awt.Shape border = new RoundRectangle2D.Double((b.left + 2) * density, (b.top + 2) * density,
                (b.width() - 4) * density, (b.height() - 4) * density, 24 * density, 24 * density);
        java.awt.geom.PathIterator it = new java.awt.geom.FlatteningPathIterator(border.getPathIterator(null), .25);
        java.util.List<double[]> points = new java.util.ArrayList<double[]>();
        double[] coords = new double[6]; double startX=0,startY=0,lastX=0,lastY=0,total=0;
        while(!it.isDone()) {
            int type=it.currentSegment(coords);
            if(type==java.awt.geom.PathIterator.SEG_MOVETO) { startX=lastX=coords[0]; startY=lastY=coords[1]; points.add(new double[]{lastX,lastY}); }
            else {
                double x=type==java.awt.geom.PathIterator.SEG_CLOSE?startX:coords[0];
                double y=type==java.awt.geom.PathIterator.SEG_CLOSE?startY:coords[1];
                total+=Math.hypot(x-lastX,y-lastY); points.add(new double[]{x,y}); lastX=x;lastY=y;
            }
            it.next();
        }
        java.awt.geom.Path2D path=new java.awt.geom.Path2D.Double();
        double remaining=total*Math.max(0,Math.min(1,fraction));
        path.moveTo(points.get(0)[0],points.get(0)[1]);
        for(int i=1;i<points.size() && remaining>0;i++) {
            double[] before=points.get(i-1), after=points.get(i);
            double length=Math.hypot(after[0]-before[0],after[1]-before[1]);
            double ratio=length==0?1:Math.min(1,remaining/length);
            path.lineTo(before[0]+(after[0]-before[0])*ratio,before[1]+(after[1]-before[1])*ratio);
            remaining-=length;
        }
        graphics.draw(path);
    }
    public void dispose() { graphics.dispose(); }
}
