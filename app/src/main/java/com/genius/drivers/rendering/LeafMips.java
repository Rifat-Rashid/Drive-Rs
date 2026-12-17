package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.utils.BufferUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/** Straight-alpha cutouts. Downsample RGB by covered area and keep the alpha
 * test near its level-zero coverage. The original textures remain untouched. */
final class LeafMips implements TextureData {
    private static final int CUT=115; // 0.45 in both sun and surface shaders
    private final String path;
    private int[] rgba;
    private int width,height;

    private LeafMips(String path) { this.path=path; }

    static Texture grass() { return open(null); }

    static Texture open(String path) {
        Texture texture=new Texture(new LeafMips(path));
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        texture.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        return texture;
    }

    @Override public void prepare() {
        if (path==null) {
            width=GrassShapes.WIDTH;
            height=GrassShapes.TILE;
            rgba=GrassShapes.atlas();
            return;
        }
        Pixmap pixels=PackTexture.pixels(PackTexture.resolve(path));
        try {
            if (pixels.getFormat()!=Pixmap.Format.RGBA8888) throw new IllegalArgumentException(path);
            width=pixels.getWidth();
            height=pixels.getHeight();
            rgba=new int[width*height];
            pixels.getPixels().duplicate().order(ByteOrder.BIG_ENDIAN).asIntBuffer().get(rgba);
        } finally { pixels.dispose(); }
    }

    static int[] half(int[] source,int w,int h) {
        int width=Math.max(1,w/2), height=Math.max(1,h/2);
        int[] next=new int[width*height];
        for (int y=0;y<height;y++) for (int x=0;x<width;x++) {
            int a=0,r=0,g=0,b=0;
            for (int dy=0;dy<2;dy++) for (int dx=0;dx<2;dx++) {
                int pixel=source[Math.min(2*y+dy,h-1)*w+Math.min(2*x+dx,w-1)];
                int alpha=pixel&255;
                a+=alpha;
                r+=(pixel>>>24)*alpha;
                g+=((pixel>>>16)&255)*alpha;
                b+=((pixel>>>8)&255)*alpha;
            }
            next[y*width+x]=a==0?source[2*y*w+2*x]&0xffffff00:
                    ((r+a/2)/a<<24)|((g+a/2)/a<<16)|((b+a/2)/a<<8)|((a+2)/4);
        }
        return next;
    }

    static float coverage(int[] pixels) {
        int count=0;
        for (int pixel:pixels) if ((pixel&255)>=CUT) count++;
        return (float)count/pixels.length;
    }

    static float multiplier(int[] pixels,float target) {
        if (pixels.length<32) return 1;
        int[] histogram=new int[256];
        for (int pixel:pixels) histogram[pixel&255]++;
        int goal=Math.round(pixels.length*target);
        int count=0, difference=Integer.MAX_VALUE, cut=CUT;
        // Bound the correction so fine networks of twigs do not turn into
        // solid cards or acquire a halo. Prefer neutral for equal coverage.
        for (int i=255;i>=78;i--) {
            count+=histogram[i];
            if (i>145) continue;
            int error=Math.abs(goal-count);
            if (error<difference || error==difference && Math.abs(i-CUT)<Math.abs(cut-CUT)) {
                cut=i;
                difference=error;
            }
        }
        return (float)CUT/cut;
    }

    @Override public void consumeCustomData(int target) {
        float targetCoverage=coverage(rgba);
        ByteBuffer bytes=BufferUtils.newByteBuffer(width*height*4).order(ByteOrder.BIG_ENDIAN);
        IntBuffer pixels=bytes.asIntBuffer();
        int w=width,h=height;
        for (int level=0;;level++) {
            pixels.clear();
            float gain=level==0?1:multiplier(rgba,targetCoverage);
            if (gain==1) pixels.put(rgba);
            else for (int pixel:rgba) pixels.put((pixel&0xffffff00)|Math.min(255,Math.round(gain*(pixel&255))));
            bytes.limit(w*h*4);
            Gdx.gl.glTexImage2D(target,level,GL20.GL_RGBA,w,h,0,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,bytes);
            if (w==1 && h==1) break;
            rgba=half(rgba,w,h);
            w=Math.max(1,w/2);
            h=Math.max(1,h/2);
        }
        rgba=null;
    }

    @Override public boolean isPrepared() { return rgba!=null; }
    @Override public int getWidth() { return width; }
    @Override public int getHeight() { return height; }
    @Override public boolean isManaged() { return true; }
    @Override public Pixmap.Format getFormat() { return Pixmap.Format.RGBA8888; }
    @Override public boolean useMipMaps() { return true; }
    @Override public TextureDataType getType() { return TextureDataType.Custom; }
    @Override public boolean disposePixmap() { return false; }
    @Override public Pixmap consumePixmap() { throw new UnsupportedOperationException(); }
}
