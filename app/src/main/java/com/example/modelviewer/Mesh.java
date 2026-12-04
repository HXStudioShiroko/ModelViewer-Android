package com.example.modelviewer;

import java.util.ArrayList;
import java.util.List;

/** 简单的网格数据：位置/法线/UV/索引，已归一化到原点。 */
public class Mesh {
    public float[] positions;
    public float[] normals;
    public float[] uvs;
    public int[] indices;
    public int[] partStart;
    public int[] partCount;
    public String[] partNames;
    public float radius = 1f;

    public void normalize() {
        if (positions == null || positions.length == 0) return;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < positions.length; i += 3) {
            float x = positions[i], y = positions[i + 1], z = positions[i + 2];
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
        }
        float cx = (minX + maxX) * 0.5f, cy = (minY + maxY) * 0.5f, cz = (minZ + maxZ) * 0.5f;
        float ex = maxX - minX, ey = maxY - minY, ez = maxZ - minZ;
        float maxExtent = Math.max(ex, Math.max(ey, ez));
        float scale = maxExtent > 0.0001f ? 2.0f / maxExtent : 1.0f;
        for (int i = 0; i < positions.length; i += 3) {
            positions[i] = (positions[i] - cx) * scale;
            positions[i + 1] = (positions[i + 1] - minY) * scale;
            positions[i + 2] = (positions[i + 2] - cz) * scale;
        }
        radius = 1.0f;
    }
}
