package com.example.modelviewer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends Activity {

    private GLSurfaceView glView;
    private SceneRenderer renderer;
    private TextView status;
    private boolean browserShown = false;
    private String currentDir = Environment.getExternalStorageDirectory().getAbsolutePath();
    private int browseMode = 0; // 0=模型 1=贴图
    private boolean pickMode = false;

    private static final int REQ_READ = 2001;
    private static final int REQ_MANAGE = 2002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);

        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(3);
        renderer = new SceneRenderer();
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(glView, new FrameLayout.LayoutParams(-1, -1));

        status = new TextView(this);
        status.setTextColor(0xFFFFFFFF);
        status.setTextSize(12);
        status.setBackgroundColor(0x66000000);
        status.setText("3D 模型查看器：OBJ / STL / GLB / FBX\n先用「打开模型」授权并选择文件");
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        sp.setMargins(16, 16, 16, 16);
        root.addView(status, sp);

        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.VERTICAL);
        bars.setBackgroundColor(0xAA000000);

        LinearLayout row1 = makeRow();
        row1.addView(makeButton("打开模型", v -> ensurePermissionThenBrowse()));
        row1.addView(makeButton("复位", v -> renderer.reset()));
        row1.addView(makeButton("放大", v -> renderer.zoom(0.85f)));
        row1.addView(makeButton("缩小", v -> renderer.zoom(1.18f)));
        bars.addView(row1);

        LinearLayout row2 = makeRow();
        row2.addView(makeButton("X-", v -> renderer.rotate(-10, 0, 0)));
        row2.addView(makeButton("X+", v -> renderer.rotate(10, 0, 0)));
        row2.addView(makeButton("Y-", v -> renderer.rotate(0, -10, 0)));
        row2.addView(makeButton("Y+", v -> renderer.rotate(0, 10, 0)));
        bars.addView(row2);

        LinearLayout row3 = makeRow();
        row3.addView(makeButton("Z-", v -> renderer.rotate(0, 0, -10)));
        row3.addView(makeButton("Z+", v -> renderer.rotate(0, 0, 10)));
        row3.addView(makeButton("俯视", v -> renderer.orbit(0, 0.8f)));
        row3.addView(makeButton("平视", v -> renderer.orbit(0, -0.8f)));
        bars.addView(row3);

        LinearLayout row4 = makeRow();
        row4.addView(makeButton("选择贴图", v -> openImagePicker()));
        row4.addView(makeButton("清除贴图", v -> { renderer.clearTexture(); status.setText("已清除自定义贴图"); }));
        row4.addView(makeButton("选择部件", v -> pickPart()));
        row4.addView(makeButton("点选三角面", v -> {
            pickMode = !pickMode;
            if (!pickMode) renderer.clearPick();
            status.setText(pickMode ? "点选模式：轻点模型选择三角面" : "已退出点选模式");
        }));
        bars.addView(row4);

        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(bars, bp);

        setContentView(root);

        glView.setOnTouchListener(new View.OnTouchListener() {
            float lastX = 0, lastY = 0, downX = 0, downY = 0;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    lastX = downX = e.getX();
                    lastY = downY = e.getY();
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    renderer.orbit((e.getX() - lastX) * 0.01f, (e.getY() - lastY) * 0.01f);
                    lastX = e.getX();
                    lastY = e.getY();
                } else if (e.getAction() == MotionEvent.ACTION_UP && pickMode) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (dx * dx + dy * dy < 400) {
                        int tri = renderer.pickAt(e.getX(), e.getY(), v.getWidth(), v.getHeight());
                        status.setText(tri >= 0 ? "选中三角面 #" + tri : "没有点到三角面");
                    }
                }
                return true;
            }
        });

        ensurePermissionThenBrowse();
    }

    @Override
    protected void onResume() {
        super.onResume();
        glView.onResume();
        if (hasStoragePermission() && !browserShown) {
            browserShown = true;
            showBrowser();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        glView.onPause();
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private Button makeButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        p.setMargins(2, 2, 2, 2);
        b.setLayoutParams(p);
        return b;
    }

    // ---------------- 权限 ----------------
    private boolean isExternalStorageManagerCompat() {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            Object r = Environment.class.getMethod("isExternalStorageManager").invoke(null);
            return r instanceof Boolean && (Boolean) r;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            return isExternalStorageManagerCompat();
        }
        if (Build.VERSION.SDK_INT >= 23) {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void ensurePermissionThenBrowse() {
        if (hasStoragePermission()) {
            browserShown = true;
            showBrowser();
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent i = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION");
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivityForResult(i, REQ_MANAGE);
            } catch (Exception e) {
                try {
                    startActivityForResult(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"), REQ_MANAGE);
                } catch (Exception e2) {
                    Toast.makeText(this, "无法打开文件管理权限设置", Toast.LENGTH_LONG).show();
                }
            }
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_READ);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_READ) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                browserShown = true;
                showBrowser();
            } else {
                Toast.makeText(this, "没有文件权限，无法浏览内部存储", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MANAGE) {
            if (hasStoragePermission()) {
                browserShown = true;
                showBrowser();
            } else {
                Toast.makeText(this, "未授予「所有文件访问」权限", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------------- 文件浏览 ----------------
    private void showBrowser() {
        File dir = new File(currentDir);
        if (!dir.exists() || !dir.canRead()) {
            currentDir = Environment.getExternalStorageDirectory().getAbsolutePath();
            dir = new File(currentDir);
        }
        File[] files = dir.listFiles();
        if (files == null) files = new File[0];
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });

        List<String> names = new ArrayList<>();
        List<File> entries = new ArrayList<>();
        if (dir.getParentFile() != null) {
            names.add(".. (上级目录)");
            entries.add(dir.getParentFile());
        }
        for (File f : files) {
            if (f.isHidden()) continue;
            if (f.isDirectory()) {
                names.add("[目录] " + f.getName());
                entries.add(f);
            } else {
                String n = f.getName().toLowerCase();
                boolean model = n.endsWith(".obj") || n.endsWith(".stl") || n.endsWith(".glb") || n.endsWith(".fbx");
                boolean image = n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp") || n.endsWith(".bmp");
                if ((browseMode == 0 && model) || (browseMode == 1 && image)) {
                    names.add(f.getName() + "   (" + (f.length() / 1024) + " KB)");
                    entries.add(f);
                }
            }
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("内部存储：" + currentDir);
        b.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names),
                (d, which) -> {
                    File f = entries.get(which);
                    if (f.isDirectory()) {
                        currentDir = f.getAbsolutePath();
                        showBrowser();
                    } else if (browseMode == 1) {
                        loadTexture(f);
                    } else {
                        loadModel(f);
                    }
                });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private void openImagePicker() {
        browseMode = 1;
        browserShown = true;
        showBrowser();
    }

    private void loadTexture(File f) {
        browseMode = 0;
        ProgressDialog pd = ProgressDialog.show(this, "加载贴图", f.getName(), true, false);
        new Thread(() -> {
            try {
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bmp == null) throw new Exception("无法解码图片");
                renderer.setTexture(bmp);
                runOnUiThread(() -> {
                    pd.dismiss();
                    status.setText("贴图：" + f.getName() + "\n选择部件可单独查看");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pd.dismiss();
                    Toast.makeText(MainActivity.this, "贴图加载失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void pickPart() {
        int n = renderer.getPartCount();
        if (n <= 0) {
            Toast.makeText(this, "还没有加载模型", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[n + 1];
        items[0] = "全部（整个模型）";
        for (int i = 0; i < n; i++) items[i + 1] = (i + 1) + ". " + renderer.getPartName(i);
        new AlertDialog.Builder(this)
                .setTitle("选择部件 / MESH")
                .setItems(items, (d, which) -> {
                    renderer.setPart(which - 1);
                    status.setText(which == 0 ? "显示：全部" : "显示部件：" + items[which]);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void loadModel(File f) {
        ProgressDialog pd = ProgressDialog.show(this, "加载模型", f.getName(), true, false);
        new Thread(() -> {
            try {
                Mesh m = ModelLoader.load(f);
                renderer.setMesh(m);
                runOnUiThread(() -> {
                    pd.dismiss();
                    status.setText("模型：" + f.getName() + "\n三角面：" + (m.indices.length / 3)
                            + "\n按钮旋转 / 放大缩小；拖拽可环视");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pd.dismiss();
                    Toast.makeText(MainActivity.this, "加载失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }
}
