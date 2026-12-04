#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#include <assimp/cimport.h>
#include <assimp/scene.h>
#include <assimp/postprocess.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "assimpviewer", __VA_ARGS__)

// 返回 Object[]{ float[] 顶点(每顶点 8 个: pos3+nrm3+uv2), int[] 索引 }
extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_example_modelviewer_ModelLoader_nativeLoadModel(JNIEnv *env, jclass clazz, jstring jpath) {
    (void) clazz;
    const char *path = env->GetStringUTFChars(jpath, NULL);
    if (!path) return NULL;

    unsigned int flags = aiProcess_Triangulate
                       | aiProcess_FlipUVs
                       | aiProcess_PreTransformVertices
                       | aiProcess_GenSmoothNormals
                       | aiProcess_JoinIdenticalVertices;
    const aiScene *scene = aiImportFile(path, flags);
    env->ReleaseStringUTFChars(jpath, path);
    if (!scene) {
        const char *err = aiGetErrorString();
        LOGI("import failed: %s", err ? err : "?");
        return NULL;
    }

    size_t totalVerts = 0, totalIndices = 0;
    for (unsigned int mi = 0; mi < scene->mNumMeshes; mi++) {
        const aiMesh *m = scene->mMeshes[mi];
        totalVerts += m->mNumVertices;
        totalIndices += m->mNumFaces * 3;
    }
    LOGI("meshes=%u verts=%zu indices=%zu", scene->mNumMeshes, totalVerts, totalIndices);
    if (totalVerts == 0 || totalIndices == 0) {
        aiReleaseImport(scene);
        return NULL;
    }

    float *verts = (float *) malloc(totalVerts * 8 * sizeof(float));
    int *indices = (int *) malloc(totalIndices * sizeof(int));
    int *parts = (int *) malloc(scene->mNumMeshes * 2 * sizeof(int));
    if (!verts || !indices || !parts) {
        free(verts);
        free(indices);
        free(parts);
        aiReleaseImport(scene);
        return NULL;
    }

    size_t vp = 0, ip = 0, base = 0;
    for (unsigned int mi = 0; mi < scene->mNumMeshes; mi++) {
        parts[mi * 2] = (int) ip;
        const aiMesh *m = scene->mMeshes[mi];
        for (unsigned int v = 0; v < m->mNumVertices; v++) {
            aiVector3D p = m->mVertices[v];
            aiVector3D n = m->mNormals ? m->mNormals[v] : aiVector3D(0.0f, 1.0f, 0.0f);
            aiVector3D uv = m->mTextureCoords[0] ? m->mTextureCoords[0][v] : aiVector3D(0.0f, 0.0f, 0.0f);
            verts[vp++] = p.x; verts[vp++] = p.y; verts[vp++] = p.z;
            verts[vp++] = n.x; verts[vp++] = n.y; verts[vp++] = n.z;
            verts[vp++] = uv.x; verts[vp++] = uv.y;
        }
        for (unsigned int f = 0; f < m->mNumFaces; f++) {
            const aiFace &face = m->mFaces[f];
            if (face.mNumIndices < 3) continue;
            indices[ip++] = (int) (base + face.mIndices[0]);
            indices[ip++] = (int) (base + face.mIndices[1]);
            indices[ip++] = (int) (base + face.mIndices[2]);
        }
        parts[mi * 2 + 1] = (int) ip - parts[mi * 2];
        base += m->mNumVertices;
    }

    jfloatArray vArr = env->NewFloatArray((jsize) (totalVerts * 8));
    jintArray iArr = env->NewIntArray((jsize) totalIndices);
    jintArray pArr = env->NewIntArray((jsize) (scene->mNumMeshes * 2));
    if (vArr) env->SetFloatArrayRegion(vArr, 0, (jsize) (totalVerts * 8), verts);
    if (iArr) env->SetIntArrayRegion(iArr, 0, (jsize) totalIndices, indices);
    if (pArr) env->SetIntArrayRegion(pArr, 0, (jsize) (scene->mNumMeshes * 2), parts);

    jclass strClass = env->FindClass("java/lang/String");
    jobjectArray nArr = env->NewObjectArray((jsize) scene->mNumMeshes, strClass, NULL);
    for (unsigned int mi = 0; mi < scene->mNumMeshes; mi++) {
        jstring js = env->NewStringUTF(scene->mMeshes[mi]->mName.C_Str());
        env->SetObjectArrayElement(nArr, (jsize) mi, js);
        env->DeleteLocalRef(js);
    }

    free(verts);
    free(indices);
    free(parts);
    aiReleaseImport(scene);

    jclass objClass = env->FindClass("java/lang/Object");
    jobjectArray out = env->NewObjectArray(4, objClass, NULL);
    if (out) {
        env->SetObjectArrayElement(out, 0, vArr);
        env->SetObjectArrayElement(out, 1, iArr);
        env->SetObjectArrayElement(out, 2, pArr);
        env->SetObjectArrayElement(out, 3, nArr);
    }
    return out;
}
