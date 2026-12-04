package com.example.modelviewer;

import android.graphics.Bitmap;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class SceneRenderer implements GLSurfaceView.Renderer {

    private Mesh mesh;
    private int prog, gridProg;
    private int uMVP, uModel, uColor, uCam, uUseTex, uTex;
    private int aPos, aNrm, aUV;
    private int gridMVP, gridPos, gridColor;
    private int vboPos, vboNrm, vboUV, ibo;
    private int gridVbo, gridCount;

    private final float[] proj = new float[16];
    private final float[] view = new float[16];
    private final float[] model = new float[16];
    private final float[] mvp = new float[16];

    private float rotX = 0, rotY = 0, rotZ = 0;
    private float yaw = 0.6f, pitch = 0.35f, dist = 4.0f;
    private float centerY = 1.0f;
    private volatile boolean dirty = true;

    private volatile int pickedTri = -1;
    private volatile boolean hlDirty = false;
    private final float[] hlVerts = new float[18];
    private int hlVbo = 0;
    private final float[] lastMVP = new float[16];
    private final float[] lastProj = new float[16];
    private final float[] lastView = new float[16];
    private final float[] lastModel = new float[16];

    private Bitmap pendingTexture;
    private int texId = 0;
    private volatile boolean useTexture = false;
    private volatile int partIndex = -1;

    public void setMesh(Mesh m) {
        this.mesh = m;
        this.centerY = 1.0f;
        this.partIndex = -1;
        dirty = true;
    }

    public void setPart(int index) {
        partIndex = index;
    }

    public int getPartCount() {
        return mesh == null || mesh.partNames == null ? 0 : mesh.partNames.length;
    }

    public String getPartName(int i) {
        return mesh == null || mesh.partNames == null ? "" : mesh.partNames[i];
    }

    public void setTexture(Bitmap bmp) {
        pendingTexture = bmp;
        useTexture = bmp != null;
    }

    public void clearTexture() {
        useTexture = false;
        pendingTexture = null;
    }

    public void rotate(float dx, float dy, float dz) {
        rotX += dx; rotY += dy; rotZ += dz;
    }

    public void zoom(float factor) {
        dist = Math.max(1.2f, Math.min(30f, dist * factor));
    }

    public void reset() {
        rotX = rotY = rotZ = 0;
        yaw = 0.6f; pitch = 0.35f; dist = 4.0f;
        partIndex = -1;
    }

    public void clearPick() {
        pickedTri = -1;
    }

    public int pickAt(float sx, float sy, int w, int h) {
        if (mesh == null || w <= 0 || h <= 0) return -1;
        float[] inv = new float[16];
        float[] mvp = new float[16];
        Matrix.multiplyMM(mvp, 0, lastView, 0, lastModel, 0);
        Matrix.multiplyMM(mvp, 0, lastProj, 0, mvp, 0);
        if (!Matrix.invertM(inv, 0, mvp, 0)) return -1;

        float nx = 2f * sx / w - 1f;
        float ny = 1f - 2f * sy / h;
        float[] near = new float[4];
        float[] far = new float[4];
        float[] p = new float[4];
        Matrix.multiplyMV(p, 0, inv, 0, new float[]{nx, ny, -1f, 1f}, 0);
        for (int i = 0; i < 4; i++) near[i] = p[i] / p[3];
        Matrix.multiplyMV(p, 0, inv, 0, new float[]{nx, ny, 1f, 1f}, 0);
        for (int i = 0; i < 4; i++) far[i] = p[i] / p[3];

        float ox = near[0], oy = near[1], oz = near[2];
        float dx = far[0] - near[0], dy = far[1] - near[1], dz = far[2] - near[2];
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-6) return -1;
        dx /= len; dy /= len; dz /= len;

        int bestTri = -1;
        float bestT = Float.MAX_VALUE;
        float[] a = new float[3], b = new float[3], c = new float[3];
        int pi = partIndex;
        int start = 0, count = mesh.indices.length;
        if (pi >= 0 && mesh.partStart != null && pi < mesh.partStart.length) {
            start = mesh.partStart[pi];
            count = mesh.partCount[pi];
        }
        for (int i = start; i + 2 < start + count; i += 3) {
            int i0 = mesh.indices[i] * 3, i1 = mesh.indices[i + 1] * 3, i2 = mesh.indices[i + 2] * 3;
            toWorld(mesh.positions, i0, a);
            toWorld(mesh.positions, i1, b);
            toWorld(mesh.positions, i2, c);
            float[] t = intersect(ox, oy, oz, dx, dy, dz, a, b, c);
            if (t != null && t[0] < bestT) {
                bestT = t[0];
                bestTri = i / 3;
                fillHighlight(a, b, c);
                hlDirty = true;
            }
        }
        pickedTri = bestTri;
        return bestTri;
    }

    private void toWorld(float[] p, int o, float[] out) {
        float x = p[o], y = p[o + 1], z = p[o + 2];
        out[0] = lastModel[0] * x + lastModel[4] * y + lastModel[8] * z + lastModel[12];
        out[1] = lastModel[1] * x + lastModel[5] * y + lastModel[9] * z + lastModel[13];
        out[2] = lastModel[2] * x + lastModel[6] * y + lastModel[10] * z + lastModel[14];
    }

    private float[] intersect(float ox, float oy, float oz, float dx, float dy, float dz,
                              float[] a, float[] b, float[] c) {
        float e1x = b[0] - a[0], e1y = b[1] - a[1], e1z = b[2] - a[2];
        float e2x = c[0] - a[0], e2y = c[1] - a[1], e2z = c[2] - a[2];
        float px = dy * e2z - dz * e2y, py = dz * e2x - dx * e2z, pz = dx * e2y - dy * e2x;
        float det = e1x * px + e1y * py + e1z * pz;
        if (Math.abs(det) < 1e-8) return null;
        float inv = 1f / det;
        float tx = ox - a[0], ty = oy - a[1], tz = oz - a[2];
        float u = (tx * px + ty * py + tz * pz) * inv;
        if (u < 0 || u > 1) return null;
        float qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x;
        float v = (dx * qx + dy * qy + dz * qz) * inv;
        if (v < 0 || u + v > 1) return null;
        float t = (e2x * qx + e2y * qy + e2z * qz) * inv;
        if (t <= 0) return null;
        return new float[]{t};
    }

    private void fillHighlight(float[] a, float[] b, float[] c) {
        float[] pts = {a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]};
        for (int i = 0; i < 3; i++) {
            hlVerts[i * 6] = pts[i * 3];
            hlVerts[i * 6 + 1] = pts[i * 3 + 1];
            hlVerts[i * 6 + 2] = pts[i * 3 + 2];
            hlVerts[i * 6 + 3] = 1f;
            hlVerts[i * 6 + 4] = 0.15f;
            hlVerts[i * 6 + 5] = 0.15f;
        }
    }

    public void orbit(float dx, float dy) {
        yaw += dx;
        pitch = Math.max(-1.4f, Math.min(1.4f, pitch + dy));
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES30.glClearColor(0.09f, 0.09f, 0.12f, 1f);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glEnable(GLES30.GL_CULL_FACE);
        GLES30.glCullFace(GLES30.GL_BACK);

        String vs =
                "#version 300 es\n" +
                "uniform mat4 uMVP; uniform mat4 uModel;\n" +
                "in vec3 aPos; in vec3 aNrm; in vec2 aUV;\n" +
                "out vec3 vN; out vec3 vW; out vec2 vUV;\n" +
                "void main(){ vec4 w = uModel * vec4(aPos,1.0); vW=w.xyz; vN=mat3(uModel)*aNrm; vUV=aUV; gl_Position=uMVP*vec4(aPos,1.0); }";
        String fs =
                "#version 300 es\n" +
                "precision mediump float;\n" +
                "uniform vec3 uColor; uniform vec3 uCam; uniform int uUseTex; uniform sampler2D uTex;\n" +
                "in vec3 vN; in vec3 vW; in vec2 vUV;\n" +
                "out vec4 frag;\n" +
                "void main(){ vec3 N=normalize(vN); vec3 L=normalize(vec3(0.5,1.0,0.35)); vec3 V=normalize(uCam-vW);\n" +
                " float ndl=max(dot(N,L),0.0); float amb=0.35; vec3 H=normalize(L+V); float spec=pow(max(dot(N,H),0.0),32.0)*0.25;\n" +
                " vec3 base = uUseTex==1 ? texture(uTex, vUV).rgb : uColor;\n" +
                " vec3 c=base*(amb+0.75*ndl)+vec3(spec); frag=vec4(c,1.0); }";
        prog = buildProgram(vs, fs);
        uMVP = GLES30.glGetUniformLocation(prog, "uMVP");
        uModel = GLES30.glGetUniformLocation(prog, "uModel");
        uColor = GLES30.glGetUniformLocation(prog, "uColor");
        uCam = GLES30.glGetUniformLocation(prog, "uCam");
        uUseTex = GLES30.glGetUniformLocation(prog, "uUseTex");
        uTex = GLES30.glGetUniformLocation(prog, "uTex");
        aPos = GLES30.glGetAttribLocation(prog, "aPos");
        aNrm = GLES30.glGetAttribLocation(prog, "aNrm");
        aUV = GLES30.glGetAttribLocation(prog, "aUV");

        String gvs =
                "#version 300 es\n" +
                "uniform mat4 uMVP; in vec3 aPos; in vec3 aColor; out vec3 vC;\n" +
                "void main(){ vC=aColor; gl_Position=uMVP*vec4(aPos,1.0); }";
        String gfs =
                "#version 300 es\n precision mediump float; in vec3 vC; out vec4 frag; void main(){ frag=vec4(vC,1.0); }";
        gridProg = buildProgram(gvs, gfs);
        gridMVP = GLES30.glGetUniformLocation(gridProg, "uMVP");
        gridPos = GLES30.glGetAttribLocation(gridProg, "aPos");
        gridColor = GLES30.glGetAttribLocation(gridProg, "aColor");

        buildGrid(3.0f, 0.25f);
        dirty = true;
    }

    private int buildProgram(String vs, String fs) {
        int v = compile(GLES30.GL_VERTEX_SHADER, vs);
        int f = compile(GLES30.GL_FRAGMENT_SHADER, fs);
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, v);
        GLES30.glAttachShader(p, f);
        GLES30.glLinkProgram(p);
        return p;
    }

    private int compile(int type, String src) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        return s;
    }

    private void buildGrid(float extent, float step) {
        int lines = (int) (extent / step) * 2 + 1;
        int verts = lines * 4;
        float[] data = new float[verts * 6];
        int o = 0;
        for (float x = -extent; x <= extent + 0.001f; x += step) {
            boolean axis = Math.abs(x) < 0.001f;
            float r = axis ? 0.55f : 0.30f, g = axis ? 0.20f : 0.30f, b = axis ? 0.80f : 0.32f;
            data[o++] = x; data[o++] = 0; data[o++] = -extent; data[o++] = r; data[o++] = g; data[o++] = b;
            data[o++] = x; data[o++] = 0; data[o++] = extent; data[o++] = r; data[o++] = g; data[o++] = b;
        }
        for (float z = -extent; z <= extent + 0.001f; z += step) {
            boolean axis = Math.abs(z) < 0.001f;
            float r = axis ? 0.85f : 0.30f, g = axis ? 0.25f : 0.30f, b = axis ? 0.25f : 0.32f;
            data[o++] = -extent; data[o++] = 0; data[o++] = z; data[o++] = r; data[o++] = g; data[o++] = b;
            data[o++] = extent; data[o++] = 0; data[o++] = z; data[o++] = r; data[o++] = g; data[o++] = b;
        }
        gridCount = verts;
        gridVbo = upload(data);
    }

    private int upload(float[] data) {
        int[] buf = new int[1];
        GLES30.glGenBuffers(1, buf, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buf[0]);
        FloatBuffer fb = ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(data).position(0);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.length * 4, fb, GLES30.GL_STATIC_DRAW);
        return buf[0];
    }

    private void uploadMesh() {
        if (mesh == null) return;
        if (vboPos != 0) {
            GLES30.glDeleteBuffers(1, new int[]{vboPos}, 0);
            GLES30.glDeleteBuffers(1, new int[]{vboNrm}, 0);
            GLES30.glDeleteBuffers(1, new int[]{vboUV}, 0);
            GLES30.glDeleteBuffers(1, new int[]{ibo}, 0);
        }
        vboPos = upload(mesh.positions);
        vboNrm = upload(mesh.normals);
        vboUV = upload(mesh.uvs);

        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        ibo = b[0];
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo);
        IntBuffer ib = ByteBuffer.allocateDirect(mesh.indices.length * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        ib.put(mesh.indices).position(0);
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.length * 4, ib, GLES30.GL_STATIC_DRAW);
    }

    private void uploadTexture() {
        Bitmap bmp = pendingTexture;
        if (bmp == null) return;
        if (texId == 0) {
            int[] t = new int[1];
            GLES30.glGenTextures(1, t, 0);
            texId = t[0];
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0);
        bmp.recycle();
        pendingTexture = null;
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        GLES30.glViewport(0, 0, width, height);
        float aspect = width / (float) Math.max(1, height);
        Matrix.perspectiveM(proj, 0, 50f, aspect, 0.1f, 200f);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);
        if (dirty && mesh != null) {
            uploadMesh();
            dirty = false;
        }
        if (pendingTexture != null) uploadTexture();

        float eyeX = (float) (Math.sin(yaw) * Math.cos(pitch) * dist);
        float eyeY = centerY + (float) (Math.sin(pitch) * dist);
        float eyeZ = (float) (Math.cos(yaw) * Math.cos(pitch) * dist);
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, 0, centerY, 0, 0, 1, 0);

        if (mesh != null) {
            Matrix.setIdentityM(model, 0);
            Matrix.rotateM(model, 0, rotY, 0, 1, 0);
            Matrix.rotateM(model, 0, rotX, 1, 0, 0);
            Matrix.rotateM(model, 0, rotZ, 0, 0, 1);
            Matrix.multiplyMM(mvp, 0, view, 0, model, 0);
            Matrix.multiplyMM(mvp, 0, proj, 0, mvp, 0);
            System.arraycopy(mvp, 0, lastMVP, 0, 16);
            System.arraycopy(proj, 0, lastProj, 0, 16);
            System.arraycopy(view, 0, lastView, 0, 16);
            System.arraycopy(model, 0, lastModel, 0, 16);

            GLES30.glUseProgram(prog);
            GLES30.glUniformMatrix4fv(uMVP, 1, false, mvp, 0);
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0);
            GLES30.glUniform3f(uColor, 0.82f, 0.82f, 0.85f);
            GLES30.glUniform3f(uCam, eyeX, eyeY, eyeZ);
            GLES30.glUniform1i(uUseTex, useTexture && texId != 0 ? 1 : 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId);
            GLES30.glUniform1i(uTex, 0);

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboPos);
            GLES30.glEnableVertexAttribArray(aPos);
            GLES30.glVertexAttribPointer(aPos, 3, GLES30.GL_FLOAT, false, 0, 0);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboNrm);
            GLES30.glEnableVertexAttribArray(aNrm);
            GLES30.glVertexAttribPointer(aNrm, 3, GLES30.GL_FLOAT, false, 0, 0);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboUV);
            GLES30.glEnableVertexAttribArray(aUV);
            GLES30.glVertexAttribPointer(aUV, 2, GLES30.GL_FLOAT, false, 0, 0);

            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo);
            int pi = partIndex;
            if (pi >= 0 && mesh.partStart != null && pi < mesh.partStart.length) {
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.partCount[pi], GLES30.GL_UNSIGNED_INT,
                        mesh.partStart[pi] * 4);
            } else {
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indices.length, GLES30.GL_UNSIGNED_INT, 0);
            }
        }

        if (hlDirty) {
            if (hlVbo == 0) { int[] b = new int[1]; GLES30.glGenBuffers(1, b, 0); hlVbo = b[0]; }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, hlVbo);
            FloatBuffer fb = ByteBuffer.allocateDirect(hlVerts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            fb.put(hlVerts).position(0);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, hlVerts.length * 4, fb, GLES30.GL_DYNAMIC_DRAW);
            hlDirty = false;
        }
        if (pickedTri >= 0 && hlVbo != 0) {
            Matrix.multiplyMM(mvp, 0, proj, 0, view, 0);
            GLES30.glUseProgram(gridProg);
            GLES30.glUniformMatrix4fv(gridMVP, 1, false, mvp, 0);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, hlVbo);
            GLES30.glEnableVertexAttribArray(gridPos);
            GLES30.glVertexAttribPointer(gridPos, 3, GLES30.GL_FLOAT, false, 24, 0);
            GLES30.glEnableVertexAttribArray(gridColor);
            GLES30.glVertexAttribPointer(gridColor, 3, GLES30.GL_FLOAT, false, 24, 12);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        }

        // 地面网格（y=0）
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0);
        GLES30.glUseProgram(gridProg);
        GLES30.glUniformMatrix4fv(gridMVP, 1, false, mvp, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo);
        GLES30.glEnableVertexAttribArray(gridPos);
        GLES30.glVertexAttribPointer(gridPos, 3, GLES30.GL_FLOAT, false, 24, 0);
        GLES30.glEnableVertexAttribArray(gridColor);
        GLES30.glVertexAttribPointer(gridColor, 3, GLES30.GL_FLOAT, false, 24, 12);
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, gridCount);
    }
}
