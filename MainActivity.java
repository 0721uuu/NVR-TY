package com.example.malodyreplaygen;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_PICK_MAP = 1001;
    private static final int REQ_SAVE_MR  = 1002;

    private TextView tvMapPath, tvLog, tvExpectedAcc;
    private EditText etBest, etCool, etGood, etMiss;
    private Spinner spJudge;
    private Uri mapUri;

    private double pBest, pCool, pGood, pMiss;
    private ReplayGenerator.JudgeLevel pJudge = ReplayGenerator.JudgeLevel.C;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvMapPath     = findViewById(R.id.tv_map_path);
        tvLog         = findViewById(R.id.tv_log);
        tvExpectedAcc = findViewById(R.id.tv_expected_acc);
        etBest        = findViewById(R.id.et_best_rate);
        etCool        = findViewById(R.id.et_cool_rate);
        etGood        = findViewById(R.id.et_good_rate);
        etMiss        = findViewById(R.id.et_miss_rate);
        spJudge       = findViewById(R.id.sp_judge_level);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item,
                new String[]{"C 判（标准，±40/±110）", "B 判（±47/±118）",
                        "D 判（±34/±105）", "E 判（±25/±105）", "A 判（±60/±135）"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spJudge.setAdapter(adapter);
        spJudge.setSelection(0); // 默认 C

        TextWatcher accWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                calculateExpectedAcc();
            }
        };
        etBest.addTextChangedListener(accWatcher);
        etCool.addTextChangedListener(accWatcher);
        etGood.addTextChangedListener(accWatcher);
        etMiss.addTextChangedListener(accWatcher);

        calculateExpectedAcc();

        findViewById(R.id.btn_pick_map).setOnClickListener(v -> pickMap());
        findViewById(R.id.btn_save).setOnClickListener(v -> onSave());
    }

    private void calculateExpectedAcc() {
        try {
            double b = parseOrZero(etBest);
            double c = parseOrZero(etCool);
            double g = parseOrZero(etGood);
            double m = parseOrZero(etMiss);

            double total = b + c + g + m;
            if (total <= 0) {
                tvExpectedAcc.setText("预计 ACC：--");
                return;
            }

            double rb = b / total;
            double rc = c / total;
            double rg = g / total;

            double acc = (rb * 1.0 + rc * 0.7 + rg * 0.3) * 100.0;
            acc = Math.max(0.0, Math.min(100.0, acc));

            tvExpectedAcc.setText(String.format(Locale.US, "预计 ACC：%.2f%%", acc));
        } catch (Exception e) {
            tvExpectedAcc.setText("预计 ACC：--");
        }
    }

    private void pickMap() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_PICK_MAP);
    }

    private void onSave() {
        if (mapUri == null) { appendLog("请先选择 .mc 谱面"); return; }
        try {
            pBest = parseOrZero(etBest); pCool = parseOrZero(etCool);
            pGood = parseOrZero(etGood); pMiss = parseOrZero(etMiss);
        } catch (NumberFormatException e) { appendLog("比例必须是数字：" + e); return; }
        if (pBest + pCool + pGood + pMiss <= 0) { appendLog("至少一个占比 > 0"); return; }
        if (pBest < 0 || pCool < 0 || pGood < 0 || pMiss < 0) { appendLog("比例不能为负"); return; }

        int sel = spJudge.getSelectedItemPosition();
        pJudge = (sel == 1) ? ReplayGenerator.JudgeLevel.B
               : (sel == 2) ? ReplayGenerator.JudgeLevel.D
               : (sel == 3) ? ReplayGenerator.JudgeLevel.E
               : (sel == 4) ? ReplayGenerator.JudgeLevel.A
               : ReplayGenerator.JudgeLevel.C;

        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        i.putExtra(Intent.EXTRA_TITLE, deriveMrName(mapUri));
        startActivityForResult(i, REQ_SAVE_MR);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();

        if (req == REQ_PICK_MAP) {
            String name = displayName(uri).toLowerCase();
            if (!(name.endsWith(".mc") || name.endsWith(".json"))) {
                appendLog("请选择 .mc（当前：" + name + "）"); return;
            }
            mapUri = uri;
            tvMapPath.setText(displayName(uri));
            appendLog("已选择：" + displayName(uri));
        } else if (req == REQ_SAVE_MR) {
            doGenerate(uri);
        }
    }

    private void doGenerate(Uri outUri) {
        final Uri inUri = mapUri;
        final double b = pBest, c = pCool, g = pGood, m = pMiss;
        final ReplayGenerator.JudgeLevel lv = pJudge;

        setEnabled(false);
        appendLog("开始生成…");

        new Thread(() -> {
            String text;
            try (InputStream in = getContentResolver().openInputStream(inUri);
                 OutputStream out = getContentResolver().openOutputStream(outUri)) {
                if (in == null || out == null) throw new java.io.IOException("无法打开流");
                text = ReplayGenerator.generateFromScratch(in, out, b, c, g, m, lv);
            } catch (Exception e) { text = "失败：" + e; }
            final String f = text;
            runOnUiThread(() -> { appendLog(f); setEnabled(true); });
        }).start();
    }

    private static double parseOrZero(EditText e) {
        String s = e.getText().toString().trim();
        return s.isEmpty() ? 0.0 : Double.parseDouble(s);
    }

    private static String displayName(Uri u) {
        String s = u.getLastPathSegment();
        if (s == null) return u.toString();
        int i = s.lastIndexOf('/');
        return i >= 0 ? s.substring(i + 1) : s;
    }

    private static String deriveMrName(Uri u) {
        String s = displayName(u);
        int d = s.lastIndexOf('.');
        if (d > 0) s = s.substring(0, d);
        return (s.isEmpty() ? "output" : s) + ".mr";
    }

    private void appendLog(String s) {
        if (s == null) return;
        tvLog.append(s);
        if (!s.endsWith("\n")) tvLog.append("\n");
        View p = (View) tvLog.getParent();
        if (p instanceof android.widget.ScrollView)
            ((android.widget.ScrollView) p).post(() ->
                    ((android.widget.ScrollView) p).fullScroll(View.FOCUS_DOWN));
    }

    private void setEnabled(boolean en) {
        findViewById(R.id.btn_pick_map).setEnabled(en);
        findViewById(R.id.btn_save).setEnabled(en);
        spJudge.setEnabled(en);
    }
}