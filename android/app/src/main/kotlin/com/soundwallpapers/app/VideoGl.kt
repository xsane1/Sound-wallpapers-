package com.soundwallpapers.app

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES11Ext
import android.opengl.GLES20 as GL
import android.os.Handler
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/** Original ES 2.0 renderer; owns EGL and the decoder input surface on its calling thread. */
internal class VideoGl(private val window: Surface, private val handler: Handler, private val onFrame: () -> Unit) {
    private var display=EGL14.EGL_NO_DISPLAY
    private var context=EGL14.EGL_NO_CONTEXT
    private var eglSurface=EGL14.EGL_NO_SURFACE
    private var texture=0
    private var program=0
    private var input: SurfaceTexture?=null
    private var decoderSurface: Surface?=null
    private val matrix=FloatArray(16)
    private val vertices=ByteBuffer.allocateDirect(16*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var hasFrame=false
    val surface: Surface get() = checkNotNull(decoderSurface)

    init {
        try {
            display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display!=EGL14.EGL_NO_DISPLAY)
            val version=IntArray(2)
            check(EGL14.eglInitialize(display,version,0,version,1))
            val configs=arrayOfNulls<EGLConfig>(1)
            val count=IntArray(1)
            val attributes=intArrayOf(EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,EGL14.EGL_RED_SIZE,8,
                EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE)
            check(EGL14.eglChooseConfig(display,attributes,0,configs,0,1,count,0)&&count[0]>0)
            val config=checkNotNull(configs[0])
            context=EGL14.eglCreateContext(display,config,EGL14.EGL_NO_CONTEXT,intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
            check(context!=EGL14.EGL_NO_CONTEXT)
            eglSurface=EGL14.eglCreateWindowSurface(display,config,window,intArrayOf(EGL14.EGL_NONE),0)
            check(eglSurface!=EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display,eglSurface,eglSurface,context))
            EGL14.eglSwapInterval(display,1)
            program=link()
            val ids=IntArray(1); GL.glGenTextures(1,ids,0); texture=ids[0]
            check(texture!=0)
            GL.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
            GL.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
            input=SurfaceTexture(texture).also{ it.setOnFrameAvailableListener({ onFrame() },handler) }
            decoderSurface=Surface(checkNotNull(input))
        } catch(e: Exception) { close(); throw e }
    }

    fun draw(videoWidth: Int,videoHeight: Int, settings: VideoSettings, dim: Float, newFrame: Boolean) {
        val st=input ?: return
        check(EGL14.eglMakeCurrent(display,eglSurface,eglSurface,context))
        if(newFrame){st.updateTexImage();st.getTransformMatrix(matrix);hasFrame=true}
        if(!hasFrame)return
        val w=IntArray(1);val h=IntArray(1)
        EGL14.eglQuerySurface(display,eglSurface,EGL14.EGL_WIDTH,w,0)
        EGL14.eglQuerySurface(display,eglSurface,EGL14.EGL_HEIGHT,h,0)
        if(w[0]<=0 || h[0]<=0)return
        val va=if(settings.rotation%2==0) max(1,videoWidth).toFloat()/max(1,videoHeight)
            else max(1,videoHeight).toFloat()/max(1,videoWidth)
        val sa=w[0].toFloat()/h[0]
        val sx:Float; val sy:Float
        if(settings.fit){sx=minOf(1f,va/sa);sy=minOf(1f,sa/va)}
        else{sx=maxOf(1f,va/sa);sy=maxOf(1f,sa/va)}
        // UV rotation is applied before the producer's SurfaceTexture transform.
        val corners=floatArrayOf(0f,0f, 1f,0f, 0f,1f, 1f,1f)
        val positions=floatArrayOf(-sx,-sy,sx,-sy,-sx,sy,sx,sy)
        vertices.clear()
        for(i in 0..3){
            var u=corners[2*i];var v=corners[2*i+1]
            repeat(settings.rotation){val old=u;u=1f-v;v=old}
            vertices.put(positions[2*i]).put(positions[2*i+1]).put(u).put(v)
        }
        vertices.position(0)
        GL.glViewport(0,0,w[0],h[0])
        GL.glClearColor(0f,0f,0f,1f);GL.glClear(GL.GL_COLOR_BUFFER_BIT)
        GL.glUseProgram(program)
        val pos=GL.glGetAttribLocation(program,"aPos")
        val uv=GL.glGetAttribLocation(program,"aUv")
        GL.glEnableVertexAttribArray(pos);GL.glVertexAttribPointer(pos,2,GL.GL_FLOAT,false,16,vertices)
        vertices.position(2)
        GL.glEnableVertexAttribArray(uv);GL.glVertexAttribPointer(uv,2,GL.GL_FLOAT,false,16,vertices)
        GL.glUniformMatrix4fv(GL.glGetUniformLocation(program,"uMatrix"),1,false,matrix,0)
        GL.glUniform1f(GL.glGetUniformLocation(program,"uBrightness"),dim)
        GL.glActiveTexture(GL.GL_TEXTURE0);GL.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
        GL.glUniform1i(GL.glGetUniformLocation(program,"uVideo"),0)
        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP,0,4)
        GL.glDisableVertexAttribArray(pos);GL.glDisableVertexAttribArray(uv)
        check(EGL14.eglSwapBuffers(display,eglSurface))
    }
    private fun compile(type:Int,source:String):Int{
        val shader=GL.glCreateShader(type)
        GL.glShaderSource(shader,source);GL.glCompileShader(shader)
        val status=IntArray(1);GL.glGetShaderiv(shader,GL.GL_COMPILE_STATUS,status,0)
        if(status[0]==0){val log=GL.glGetShaderInfoLog(shader);GL.glDeleteShader(shader);error(log)}
        return shader
    }
    private fun link():Int{
        val vs=compile(GL.GL_VERTEX_SHADER,"attribute vec2 aPos; attribute vec2 aUv; uniform mat4 uMatrix; varying vec2 vUv; void main(){gl_Position=vec4(aPos,0.0,1.0);vUv=(uMatrix*vec4(aUv,0.0,1.0)).xy;}")
        val fs=compile(GL.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES uVideo; uniform float uBrightness; varying vec2 vUv; void main(){vec4 c=texture2D(uVideo,vUv);gl_FragColor=vec4(c.rgb*uBrightness,1.0);}")
        val p=GL.glCreateProgram();GL.glAttachShader(p,vs);GL.glAttachShader(p,fs);GL.glLinkProgram(p)
        GL.glDeleteShader(vs);GL.glDeleteShader(fs)
        val status=IntArray(1);GL.glGetProgramiv(p,GL.GL_LINK_STATUS,status,0)
        if(status[0]==0){val log=GL.glGetProgramInfoLog(p);GL.glDeleteProgram(p);error(log)}
        return p
    }
    fun close(){
        input?.setOnFrameAvailableListener(null)
        decoderSurface?.release();decoderSurface=null
        input?.release();input=null
        if(display!=EGL14.EGL_NO_DISPLAY){
            if(context!=EGL14.EGL_NO_CONTEXT && eglSurface!=EGL14.EGL_NO_SURFACE &&
                EGL14.eglMakeCurrent(display,eglSurface,eglSurface,context)){
                if(program!=0)GL.glDeleteProgram(program)
                if(texture!=0)GL.glDeleteTextures(1,intArrayOf(texture),0)
            }
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
            if(eglSurface!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,eglSurface)
            if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context)
            EGL14.eglReleaseThread();EGL14.eglTerminate(display)
        }
        display=EGL14.EGL_NO_DISPLAY;context=EGL14.EGL_NO_CONTEXT;eglSurface=EGL14.EGL_NO_SURFACE
    }
}
