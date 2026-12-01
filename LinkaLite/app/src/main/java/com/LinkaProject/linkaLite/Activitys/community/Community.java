package com.LinkaProject.linkaLite;

public class Community {
    private String name;
    private String description;
    private String bannerUrl;
    private String id;
    private String iconUrl;
    private boolean isMember;
    public Community(String name, String description, String bannerUrl, String iconUrl, String id, boolean isMember) {
        this.name = name;
        this.description = description;
        this.bannerUrl = bannerUrl;
        this.iconUrl = iconUrl;
        this.id = id;
        this.isMember = isMember;
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getBannerUrl() { return bannerUrl; }
    public String getIconUrl() { return iconUrl; }
    public String getId() { return id; }
    public boolean getIsMember() {return isMember;}
}