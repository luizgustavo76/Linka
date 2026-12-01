package com.LinkaProject.linkaLite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class notificationsParser {

    public static List<NotificationMessage> parseJson(String jsonRaw) {
        List<NotificationMessage> messageList = new ArrayList<NotificationMessage>();

        if (jsonRaw == null || jsonRaw.trim().length() == 0) {
            return messageList;
        }

        try {
            JSONArray array;
            String trimmedJson = jsonRaw.trim();

            if (trimmedJson.startsWith("[")) {
                array = new JSONArray(trimmedJson);
            } else {
                JSONObject jsonObject = new JSONObject(trimmedJson);
                if (!jsonObject.has("notifications") || jsonObject.isNull("notifications")) {
                    return messageList;
                }
                Object notifNode = jsonObject.get("notifications");
                if (notifNode instanceof JSONArray) {
                    array = (JSONArray) notifNode;
                } else if (notifNode instanceof JSONObject) {
                    array = new JSONArray();
                    array.put(notifNode);
                } else {
                    return messageList;
                }
            }

            for (int i = 0; i < array.length(); i++) {
                try {
                    JSONObject itemObj = array.optJSONObject(i);
                    if (itemObj == null) {
                        continue;
                    }

                    // Se vier embrulhado em {"notifications": { ... }}, desembrulha o objeto interno
                    JSONObject obj = (itemObj.has("notifications") && !itemObj.isNull("notifications") && itemObj.optJSONObject("notifications") != null)
                            ? itemObj.optJSONObject("notifications")
                            : itemObj;

                    int id = obj.optInt("id", i + 1);
                    String content = obj.optString("content", obj.optString("message", ""));
                    String datetime = obj.optString("datetime", obj.optString("date", ""));
                    String fromUser = obj.optString("fromUser", obj.optString("from_user", "LinkaLite"));
                    String receiver = obj.optString("receiver", "");

                    // Trata "read" tanto se vier como boolean (true/false) quanto como int (1/0)
                    int read = 0;
                    Object readRaw = obj.opt("read");
                    if (readRaw instanceof Boolean) {
                        read = ((Boolean) readRaw) ? 1 : 0;
                    } else if (readRaw instanceof Number) {
                        read = ((Number) readRaw).intValue();
                    }

                    String type = obj.optString("type", "notification");

                    NotificationMessage message = new NotificationMessage(id, content, datetime, fromUser, receiver, read, type);
                    messageList.add(message);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return messageList;
    }
}