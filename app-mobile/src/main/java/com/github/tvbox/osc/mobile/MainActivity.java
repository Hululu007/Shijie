package com.github.tvbox.osc.mobile;

import android.os.Bundle;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

/**
 * 占位首页：验证 core 层可以脱离 TV 界面独立复用。
 */
public class MainActivity extends AppCompatActivity {

    private EditText etApi;
    private TextView tvStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_main);
        etApi = findViewById(R.id.et_api);
        tvStatus = findViewById(R.id.tv_status);
        etApi.setText(Hawk.get(HawkConfig.API_URL, ""));
        findViewById(R.id.btn_save).setOnClickListener(v -> save());
        findViewById(R.id.btn_load).setOnClickListener(v -> load());
    }

    private boolean save() {
        String url = etApi.getText().toString().trim();
        if (TextUtils.isEmpty(url)) {
            tvStatus.setText("接口地址为空");
            return false;
        }
        Hawk.put(HawkConfig.API_URL, url);
        return true;
    }

    private void load() {
        if (!save()) return;
        tvStatus.setText("加载中…");
        ApiConfig.get().loadConfig(true, new ApiConfig.LoadConfigCallback() {
            @Override
            public void success() {
                runOnUiThread(() -> tvStatus.setText(describe()));
            }

            @Override
            public void error(String msg) {
                runOnUiThread(() -> tvStatus.setText("加载失败：" + msg));
            }

            @Override
            public void notice(String msg) {
                runOnUiThread(() -> tvStatus.setText(msg));
            }
        }, this);
    }

    private String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append("数据源加载成功\n");
        sb.append("站点数：").append(ApiConfig.get().getSourceBeanList().size()).append('\n');
        sb.append("首页源：").append(ApiConfig.get().getHomeSourceBean().getName()).append('\n');
        sb.append("解析数：").append(ApiConfig.get().getParseBeanList().size()).append("\n\n");
        int shown = 0;
        for (SourceBean bean : ApiConfig.get().getSourceBeanList()) {
            if (shown++ >= 8) break;
            sb.append("· ").append(bean.getName()).append('\n');
        }
        return sb.toString();
    }
}
