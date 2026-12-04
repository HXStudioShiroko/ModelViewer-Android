#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include "ufbx.c"
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "fbxviewer", __VA_ARGS__)

// 返回打包数组：
// [0]=顶点数 [1]=索引数
// 之后：pos(3n), nrm(3n), uv(2n), idx(m)
JNIEXPORT jfloatArray JNICALL
Java_com_example_modelviewer_ModelLoader_nativeLoadFbx(JNIEnv *env, jclass clazz, jstring jpath) {
    (void)clazz;
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (!path) return NULL;

    ufbx_load_opts opts;
    memset(&opts, 0, sizeof(opts));
    ufbx_error error;
    ufbx_scene *scene = ufbx_load_file(path, &opts, &error);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (!scene) return NULL;

    LOGI("loaded scene=%p meshes=%zu", (void*)scene, scene->meshes.count);
    size_t totalVerts = 0, totalTris = 0;
    for (size_t i = 0; i < scene->meshes.count; i++) {
        ufbx_mesh *m = scene->meshes.data[i];
        if (i < 2) { ufbx_vec3 p0 = ufbx_get_vertex_vec3(&m->vertex_position, 0); LOGI("mesh %zu ni=%zu v0=(%f,%f,%f) inst=%zu", i, m->num_indices, (double)p0.x, (double)p0.y, (double)p0.z, m->instances.count); }
        if (m->num_indices == 0 || m->vertex_position.indices.count < m->num_indices) continue;
        for (size_t f = 0; f < m->faces.count; f++) {
            uint32_t n = m->faces.data[f].num_indices;
            if (n >= 3) totalVerts += n;
            if (n >= 3) totalTris += (n - 2);
        }
    }
    if (totalVerts == 0 || totalTris == 0) {
        ufbx_free_scene(scene);
        return NULL;
    }

    LOGI("meshes=%zu verts=%zu tris=%zu", scene->meshes.count, totalVerts, totalTris);
    size_t flen = 2 + totalVerts * 8 + totalTris * 3;
    LOGI("flen=%zu bytes=%zu", flen, flen * 4);
    float *buf = (float *) malloc(flen * sizeof(float));
    if (!buf) {
        ufbx_free_scene(scene);
        return NULL;
    }
    buf[0] = (float) totalVerts;
    buf[1] = (float) (totalTris * 3);
    size_t vp = 2;
    size_t ip = 2 + totalVerts * 8;
    size_t base = 0;

    for (size_t i = 0; i < scene->meshes.count; i++) {
        ufbx_mesh *m = scene->meshes.data[i];
        if (i < 2) { ufbx_vec3 p0 = ufbx_get_vertex_vec3(&m->vertex_position, 0); LOGI("mesh %zu ni=%zu v0=(%f,%f,%f) inst=%zu", i, m->num_indices, (double)p0.x, (double)p0.y, (double)p0.z, m->instances.count); }
        if (m->num_indices == 0 || m->vertex_position.indices.count < m->num_indices) continue;
        int hasNormal = m->vertex_normal.indices.count >= m->num_indices;
        int hasUv = m->vertex_uv.indices.count >= m->num_indices;
        ufbx_matrix xf;
        int hasXf = m->instances.count > 0;
        if (hasXf) xf = m->instances.data[0]->geometry_to_world;
        for (size_t f = 0; f < m->faces.count; f++) {
            ufbx_face face = m->faces.data[f];
            uint32_t n = face.num_indices;
            if (n < 3) continue;
            for (uint32_t k = 0; k < n; k++) {
                size_t idx = face.index_begin + k;
                ufbx_vec3 p = ufbx_get_vertex_vec3(&m->vertex_position, idx);
                ufbx_vec3 nr = hasNormal ? ufbx_get_vertex_vec3(&m->vertex_normal, idx)
                                         : (ufbx_vec3) {0.0f, 1.0f, 0.0f};
                ufbx_vec2 uv = hasUv ? ufbx_get_vertex_vec2(&m->vertex_uv, idx)
                                     : (ufbx_vec2) {0.0f, 0.0f};
                if (hasXf) {
                    p = ufbx_transform_position(&xf, p);
                    nr = ufbx_transform_direction(&xf, nr);
                }
                buf[vp++] = (float) p.x;
                buf[vp++] = (float) p.y;
                buf[vp++] = (float) p.z;
                buf[vp++] = (float) nr.x;
                buf[vp++] = (float) nr.y;
                buf[vp++] = (float) nr.z;
                buf[vp++] = (float) uv.x;
                buf[vp++] = (float) uv.y;
            }
            for (uint32_t k = 1; k + 1 < n; k++) {
                buf[ip++] = (float) (base + 0);
                buf[ip++] = (float) (base + k);
                buf[ip++] = (float) (base + k + 1);
            }
            base += n;
        }
    }
    ufbx_free_scene(scene);

    jfloatArray result = (*env)->NewFloatArray(env, (jsize) flen);
    if (result) (*env)->SetFloatArrayRegion(env, result, 0, (jsize) flen, buf);
    free(buf);
    return result;
}
