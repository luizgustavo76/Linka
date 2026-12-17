package com.LinkaProject.linkaLite.Activitys.community;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import com.LinkaProject.linkaLite.CommunityFeedActivity;
import com.LinkaProject.linkaLite.NewCommunity;
import com.LinkaProject.linkaLite.config;
import com.LinkaProject.linkaLite.request;

import org.json.JSONObject;

public class CommunityRedirect extends Activity {

    private String url = "";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            config cfg = new config();
            String raw = cfg.loadCfgAsJson(CommunityRedirect.this, "config.cfg");
            if (raw != null && raw.length() > 0) {
                JSONObject jsonCfg = new JSONObject(raw);
                JSONObject server = jsonCfg.optJSONObject("SERVER");
                if (server != null) {
                    String cfgUrl = server.optString("url", "").trim();
                    if (cfgUrl.length() > 0) {
                        while (cfgUrl.endsWith("/")) {
                            cfgUrl = cfgUrl.substring(0, cfgUrl.length() - 1);
                        }
                        url = cfgUrl;
                    }
                }
            }
        } catch (Exception e) {
            Log.e("LINKA_DEBUG", "Erro ao carregar config.cfg em CommunityRedirect", e);
        }

        String referenceName = "";
        if (getIntent() != null) {
            referenceName = getIntent().getStringExtra("reference_name");
            if (referenceName == null || referenceName.trim().length() == 0) {
                referenceName = getIntent().getStringExtra("communityName");
            }
        }

        if (referenceName != null && referenceName.trim().length() > 0) {
            ExistsReference(referenceName.trim());
        } else {
            finish();
        }
    }

    public void ExistsReference(final String referenceName) {
        if (url == null || url.length() == 0) {
            Toast.makeText(CommunityRedirect.this, "Servidor nao configurado", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        try {
            JSONObject jsonReference = new JSONObject();
            jsonReference.put("reference_name", referenceName);

            String endpoint = url + "/check-reference-name";

            request.requestHTTPAsync(
                endpoint,
                "POST",
                jsonReference,
                200,
                CommunityRedirect.this,
                new request.RequestCallback() {
                    @Override
                    public void onSuccess(String result) {
                        if (result == null || result.length() == 0) {
                            Toast.makeText(CommunityRedirect.this, "Falha ao verificar comunidade", Toast.LENGTH_SHORT).show();
                            finish();
                            return;
                        }

                        try {
                            JSONObject response = new JSONObject(result);
                            boolean exists = response.optBoolean("exists", false);

                            if (exists && response.has("community") && !response.isNull("community")) {
                                JSONObject community = response.getJSONObject("community");

                                String commId = String.valueOf(community.optInt("id", -1));
                                String commName = community.optString("name", referenceName);
                                String commDesc = community.optString("description", "");
                                String bannerImg = community.optString("banner_image", "");
                                String iconImg = community.optString("icon_image", "");
                                String refName = community.optString("reference_name", referenceName);

                                Intent intent = new Intent(CommunityRedirect.this, CommunityFeedActivity.class);
                                intent.putExtra("community_id", commId);
                                intent.putExtra("community_name", commName);
                                intent.putExtra("name", commName);
                                intent.putExtra("description", commDesc);
                                intent.putExtra("banner_url", bannerImg);
                                intent.putExtra("icon_url", iconImg);
                                intent.putExtra("reference_name", refName);
                                startActivity(intent);
                                finish();
                            } else {
                                Intent intent = new Intent(CommunityRedirect.this, NewCommunity.class);
                                intent.putExtra("suggested_reference_name", referenceName);
                                startActivity(intent);
                                finish();
                            }
                        } catch (Exception e) {
                            Log.e("LINKA_DEBUG", "Erro ao ler resposta de check-reference-name", e);
                            Toast.makeText(CommunityRedirect.this, "Erro ao processar resposta", Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    }

                    @Override
                    public void onError(Exception e) {
                        Log.e("LINKA_DEBUG", "Erro de rede em ExistsReference", e);
                        Toast.makeText(CommunityRedirect.this, "Erro de conexao", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                }
            );
        } catch (Exception e) {
            Log.e("LINKA_DEBUG", "Erro ao montar requisicao ExistsReference", e);
            finish();
        }
    }
}