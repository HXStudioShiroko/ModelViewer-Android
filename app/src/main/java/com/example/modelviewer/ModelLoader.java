package com.example.modelviewer;

import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** OBJ / STL / GLB 加载器（Android 纯 Java，无需 native）。 */
public class ModelLoader {

    private static boolean nativeOk = false;

    static {
        try {
            System.loadLibrary("modelnative");
            nativeOk = true;
        } catch (Throwable t) {
            nativeOk = false;
        }
    }

    private static native Object[] nativeLoadModel(String path);

    public static Mesh load(File file) throws Exception {
        String name = file.getName().toLowerCase();
        boolean supported = name.endsWith(".obj") || name.endsWith(".stl")
                || name.endsWith(".glb") || name.endsWith(".fbx");
        if (!supported) throw new Exception("不支持的格式：" + name);

        if (nativeOk) {
            try {
                Mesh m = loadNative(file);
                if (m != null) return m;
            } catch (Throwable t) {
                // 原生失败则回退纯 Java 解析
            }
        }
        if (name.endsWith(".obj")) return ensureParts(loadObj(file));
        if (name.endsWith(".stl")) return ensureParts(loadStl(file));
        if (name.endsWith(".glb")) return ensureParts(loadGlb(file));
        throw new Exception("FBX 解析失败：请用 Blender 导出为 OBJ 或 GLB 后再试。");
    }

    // ---------------- 原生 Assimp（FBX/OBJ/GLB） ----------------
    private static Mesh loadNative(File file) throws Exception {
        Object[] res = nativeLoadModel(file.getAbsolutePath());
        if (res == null || res.length < 2) return null;
        float[] v = (float[]) res[0];
        int[] idx = (int[]) res[1];
        if (v == null || idx == null || v.length < 8 || idx.length < 3) return null;
        int nv = v.length / 8;
        Mesh m = new Mesh();
        m.positions = new float[nv * 3];
        m.normals = new float[nv * 3];
        m.uvs = new float[nv * 2];
        for (int i = 0; i < nv; i++) {
            m.positions[i * 3] = v[i * 8];
            m.positions[i * 3 + 1] = v[i * 8 + 1];
            m.positions[i * 3 + 2] = v[i * 8 + 2];
            m.normals[i * 3] = v[i * 8 + 3];
            m.normals[i * 3 + 1] = v[i * 8 + 4];
            m.normals[i * 3 + 2] = v[i * 8 + 5];
            m.uvs[i * 2] = v[i * 8 + 6];
            m.uvs[i * 2 + 1] = v[i * 8 + 7];
        }
        m.indices = idx;
        int[] parts = (int[]) res[2];
        String[] names = (String[]) res[3];
        if (parts != null && names != null && parts.length >= names.length * 2) {
            m.partStart = new int[names.length];
            m.partCount = new int[names.length];
            for (int i = 0; i < names.length; i++) {
                m.partStart[i] = parts[i * 2];
                m.partCount[i] = parts[i * 2 + 1];
            }
            m.partNames = names;
        }
        m.normalize();
        ensureParts(m);
        return m;
    }

    private static Mesh ensureParts(Mesh m) {
        if (m.partNames == null || m.partNames.length == 0) {
            m.partStart = new int[]{0};
            m.partCount = new int[]{m.indices.length};
            m.partNames = new String[]{"mesh"};
        }
        return m;
    }

    // ---------------- OBJ ----------------
    private static Mesh loadObj(File file) throws Exception {
        List<float[]> vs = new ArrayList<>();
        List<float[]> vns = new ArrayList<>();
        List<float[]> vts = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        Map<String, Integer> unique = new HashMap<>();
        List<float[]> outPos = new ArrayList<>();
        List<float[]> outNrm = new ArrayList<>();
        List<float[]> outUv = new ArrayList<>();

        BufferedReader br = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8));
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+");
            if (p[0].equals("v") && p.length >= 4) {
                vs.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
            } else if (p[0].equals("vn") && p.length >= 4) {
                vns.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
            } else if (p[0].equals("vt") && p.length >= 3) {
                vts.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2])});
            } else if (p[0].equals("f") && p.length >= 4) {
                int n = p.length - 1;
                int[] vi = new int[n];
                for (int i = 0; i < n; i++) vi[i] = resolveVertex(p[i + 1], vs, vns, vts, unique, outPos, outNrm, outUv);
                for (int i = 1; i + 1 < n; i++) {
                    idx.add(vi[0]); idx.add(vi[i]); idx.add(vi[i + 1]);
                }
            }
        }
        br.close();
        if (outPos.isEmpty()) throw new Exception("OBJ 没有面数据");

        Mesh m = new Mesh();
        m.positions = flatten(outPos, 3);
        m.normals = flatten(outNrm, 3);
        m.uvs = flatten(outUv, 2);
        m.indices = new int[idx.size()];
        for (int i = 0; i < idx.size(); i++) m.indices[i] = idx.get(i);
        m.normalize();
        return m;
    }

    private static int resolveVertex(String token, List<float[]> vs, List<float[]> vns, List<float[]> vts,
                                     Map<String, Integer> unique, List<float[]> outPos, List<float[]> outNrm,
                                     List<float[]> outUv) {
        if (unique.containsKey(token)) return unique.get(token);
        String[] t = token.split("/");
        int v = Integer.parseInt(t[0]) - 1;
        int vt = t.length > 1 && !t[1].isEmpty() ? Integer.parseInt(t[1]) - 1 : -1;
        int vn = t.length > 2 && !t[2].isEmpty() ? Integer.parseInt(t[2]) - 1 : -1;
        outPos.add(vs.get(v));
        outNrm.add(vn >= 0 && vn < vns.size() ? vns.get(vn) : new float[]{0, 1, 0});
        outUv.add(vt >= 0 && vt < vts.size() ? vts.get(vt) : new float[]{0, 0});
        int id = outPos.size() - 1;
        unique.put(token, id);
        return id;
    }

    // ---------------- STL ----------------
    private static Mesh loadStl(File file) throws Exception {
        byte[] data = readAll(file);
        boolean ascii = false;
        if (data.length > 5) {
            String head = new String(data, 0, Math.min(80, data.length), StandardCharsets.US_ASCII).trim().toLowerCase();
            ascii = head.startsWith("solid") && data.length < 84 + 50L * 1000000L;
        }
        if (ascii) return loadStlAscii(file);

        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        bb.position(80);
        int tri = bb.getInt();
        if (tri <= 0 || 84 + 50L * tri > data.length) throw new Exception("STL 数据不完整");
        List<float[]> pos = new ArrayList<>();
        List<float[]> nrm = new ArrayList<>();
        int[] indices = new int[tri * 3];
        for (int i = 0; i < tri; i++) {
            float nx = bb.getFloat(), ny = bb.getFloat(), nz = bb.getFloat();
            for (int k = 0; k < 3; k++) {
                pos.add(new float[]{bb.getFloat(), bb.getFloat(), bb.getFloat()});
                nrm.add(new float[]{nx, ny, nz});
                indices[i * 3 + k] = i * 3 + k;
            }
            bb.getShort();
        }
        Mesh m = new Mesh();
        m.positions = flatten(pos, 3);
        m.normals = flatten(nrm, 3);
        m.uvs = new float[pos.size() * 2];
        m.indices = indices;
        m.normalize();
        return m;
    }

    private static Mesh loadStlAscii(File file) throws Exception {
        List<float[]> pos = new ArrayList<>();
        List<float[]> nrm = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        float[] curN = {0, 1, 0};
        BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("facet normal")) {
                String[] p = line.split("\\s+");
                curN = new float[]{Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4])};
            } else if (line.startsWith("vertex")) {
                String[] p = line.split("\\s+");
                pos.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
                nrm.add(curN);
                idx.add(pos.size() - 1);
            }
        }
        br.close();
        Mesh m = new Mesh();
        m.positions = flatten(pos, 3);
        m.normals = flatten(nrm, 3);
        m.uvs = new float[pos.size() * 2];
        m.indices = new int[idx.size()];
        for (int i = 0; i < idx.size(); i++) m.indices[i] = idx.get(i);
        m.normalize();
        return m;
    }

    // ---------------- GLB ----------------
    private static Mesh loadGlb(File file) throws Exception {
        byte[] data = readAll(file);
        if (data.length < 20) throw new Exception("GLB 太小");
        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (bb.getInt() != 0x46546C67) throw new Exception("不是 GLB 文件");
        bb.getInt();
        int length = bb.getInt();
        JSONObject root = null;
        byte[] bin = null;
        while (bb.position() + 8 <= Math.min(length, data.length)) {
            int chunkLen = bb.getInt();
            int chunkType = bb.getInt();
            int start = bb.position();
            if (chunkType == 0x4E4F534A) {
                root = new JSONObject(new String(data, start, chunkLen, StandardCharsets.UTF_8));
            } else if (chunkType == 0x004E4942) {
                bin = new byte[chunkLen];
                System.arraycopy(data, start, bin, 0, chunkLen);
            }
            bb.position(start + chunkLen);
        }
        if (root == null) throw new Exception("GLB 缺少 JSON");

        List<float[]> outPos = new ArrayList<>();
        List<float[]> outNrm = new ArrayList<>();
        List<float[]> outUv = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        JSONArray meshes = root.optJSONArray("meshes");
        JSONArray accessors = root.getJSONArray("accessors");
        JSONArray bufferViews = root.getJSONArray("bufferViews");
        if (meshes == null) throw new Exception("GLB 没有 mesh");

        for (int mi = 0; mi < meshes.length(); mi++) {
            JSONArray prims = meshes.getJSONObject(mi).getJSONArray("primitives");
            for (int pi = 0; pi < prims.length(); pi++) {
                JSONObject prim = prims.getJSONObject(pi);
                JSONObject attrs = prim.getJSONObject("attributes");
                int base = outPos.size();
                float[] p = accessorFloats(accessors, bufferViews, bin, attrs.getInt("POSITION"), 3);
                float[] n = attrs.has("NORMAL")
                        ? accessorFloats(accessors, bufferViews, bin, attrs.getInt("NORMAL"), 3)
                        : new float[(p.length / 3) * 3];
                float[] u = attrs.has("TEXCOORD_0")
                        ? accessorFloats(accessors, bufferViews, bin, attrs.getInt("TEXCOORD_0"), 2)
                        : new float[(p.length / 3) * 2];
                if (!attrs.has("NORMAL")) {
                    for (int i = 1; i < n.length; i += 3) n[i] = 1;
                }
                for (int i = 0; i < p.length; i += 3) outPos.add(new float[]{p[i], p[i + 1], p[i + 2]});
                for (int i = 0; i < n.length; i += 3) outNrm.add(new float[]{n[i], n[i + 1], n[i + 2]});
                for (int i = 0; i < u.length; i += 2) outUv.add(new float[]{u[i], u[i + 1]});
                if (prim.has("indices")) {
                    int[] ind = accessorInts(accessors, bufferViews, bin, prim.getInt("indices"));
                    for (int v : ind) idx.add(base + v);
                } else {
                    for (int i = 0; i < p.length / 3; i++) idx.add(base + i);
                }
            }
        }
        Mesh m = new Mesh();
        m.positions = flatten(outPos, 3);
        m.normals = flatten(outNrm, 3);
        m.uvs = flatten(outUv, 2);
        m.indices = new int[idx.size()];
        for (int i = 0; i < idx.size(); i++) m.indices[i] = idx.get(i);
        m.normalize();
        return m;
    }

    private static float[] accessorFloats(JSONArray accessors, JSONArray bufferViews, byte[] bin, int accessorIndex, int comps) throws Exception {
        JSONObject acc = accessors.getJSONObject(accessorIndex);
        JSONObject bv = bufferViews.getJSONObject(acc.getInt("bufferView"));
        int byteOffset = acc.optInt("byteOffset", 0) + bv.optInt("byteOffset", 0);
        int count = acc.getInt("count");
        int stride = bv.optInt("byteStride", comps * 4);
        float[] out = new float[count * comps];
        ByteBuffer bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) {
            int off = byteOffset + i * stride;
            for (int c = 0; c < comps; c++) out[i * comps + c] = bb.getFloat(off + c * 4);
        }
        return out;
    }

    private static int[] accessorInts(JSONArray accessors, JSONArray bufferViews, byte[] bin, int accessorIndex) throws Exception {
        JSONObject acc = accessors.getJSONObject(accessorIndex);
        JSONObject bv = bufferViews.getJSONObject(acc.getInt("bufferView"));
        int byteOffset = acc.optInt("byteOffset", 0) + bv.optInt("byteOffset", 0);
        int count = acc.getInt("count");
        int compType = acc.getInt("componentType");
        int compSize = compType == 5125 ? 4 : compType == 5123 ? 2 : 1;
        int stride = bv.optInt("byteStride", compSize);
        int[] out = new int[count];
        ByteBuffer bb = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) {
            int off = byteOffset + i * stride;
            if (compType == 5125) out[i] = bb.getInt(off);
            else if (compType == 5123) out[i] = bb.getShort(off) & 0xFFFF;
            else out[i] = bb.get(off) & 0xFF;
        }
        return out;
    }

    private static byte[] readAll(File file) throws Exception {
        FileInputStream in = new FileInputStream(file);
        byte[] data = new byte[(int) file.length()];
        int read = 0;
        while (read < data.length) {
            int n = in.read(data, read, data.length - read);
            if (n < 0) break;
            read += n;
        }
        in.close();
        return data;
    }

    private static float[] flatten(List<float[]> list, int comps) {
        float[] out = new float[list.size() * comps];
        for (int i = 0; i < list.size(); i++) {
            float[] v = list.get(i);
            System.arraycopy(v, 0, out, i * comps, comps);
        }
        return out;
    }
}
