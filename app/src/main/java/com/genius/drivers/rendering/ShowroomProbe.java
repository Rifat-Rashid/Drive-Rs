package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.IntArray;

/** Layer 30 contains only the stationary spheres. Ray cast the probe once, then update their colors. */
final class ShowroomProbe implements Disposable {
    // The normalized probe is at (0, .2, 0), five metres below the grid. Each unit sphere has scale .5.
    private static final int FACE=128, STRIDE=FACE+2;
    private static final double RADIUS=.25, NEAR=.3, FAR=64;
    private final Pixmap atlas=new Pixmap(5*STRIDE,STRIDE,Pixmap.Format.RGBA8888);
    private final Texture texture;
    private final IntArray hits=new IntArray();

    ShowroomProbe(int width,int height,float spacing,float rise,Pixmap colors) {
        // The bottom face and all rays below the horizon are black. A border of one additional
        // texel on each face supplies the bilinear samples across cube edges.
        atlas.setBlending(Pixmap.Blending.None);
        for (int y=0;y<STRIDE;y++) for (int x=0;x<atlas.getWidth();x++) {
            double u=2.*(x%STRIDE-.5)/FACE-1, v=2.*(y-.5)/FACE-1;
            int face=x/STRIDE;
            double dx=face<2 ? (face==0?1:-1) : u;
            double dy=face==4 ? 1 : v;
            double dz=face<2 ? u : face==4 ? v : (face==2?1:-1);
            int source=intersect(dx,dy,dz,width,height,spacing,rise);
            if (source>=0) hits.add(y*atlas.getWidth()+x,source);
        }
        recolor(colors);
        texture=new Texture(new PixmapTextureData(atlas,atlas.getFormat(),false,false,true));
        texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }

    static int intersect(double dx,double dy,double dz,int width,int height,float spacing,float rise) {
        if (dy<=0) return -1;
        double plane=rise/dy;
        int i=(int)Math.round(dx*plane/spacing+width*.5);
        int j=(int)Math.round(-dz*plane/spacing+height*.5);
        if (i<0 || j<0 || i>=width || j>=height) return -1;
        double x=(i-width*.5)*spacing, z=(height*.5-j)*spacing;
        double d2=dx*dx+dy*dy+dz*dz, proj=x*dx+rise*dy+z*dz;
        double discriminant=proj*proj-d2*(x*x+rise*rise+z*z-RADIUS*RADIUS);
        if (discriminant<0) return -1;
        double depth=(proj-Math.sqrt(discriminant))/d2;
        return depth>=NEAR && depth<=FAR ? i*height+j : -1;
    }

    private void recolor(Pixmap colors) {
        int h=colors.getHeight();
        for (int i=0;i<hits.size;i+=2) {
            int p=hits.get(i), k=hits.get(i+1);
            atlas.drawPixel(p%atlas.getWidth(),p/atlas.getWidth(),colors.getPixel(k/h,k%h));
        }
    }

    void bind(int unit,Pixmap colors,boolean refresh) {
        texture.bind(unit);
        if (refresh) {
            recolor(colors);
            Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D,0,0,0,atlas.getWidth(),atlas.getHeight(),
                    GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,atlas.getPixels());
        }
    }

    @Override public void dispose() {
        texture.dispose();
        atlas.dispose();
    }
}
