package com.LinkaProject.linkaLite;

public class Comment {
    private int commentId;
    private int postId;
    private String username;
    private String textComment;
    private int replyCount;
    private String image;

    public Comment(int commentId, int postId, String username, String textComment, String image) {
        this.commentId = commentId;
        this.postId = postId;
        this.username = username;
        this.textComment = textComment;
        this.replyCount = 0;
        this.image = image;
    }

    public int getCommentId() { return commentId; }
    public int getPostId() { return postId; }
    public String getUsername() { return username; }
    public String getTextComment() { return textComment; }
    public int getReplyCount() { return replyCount; }
    public String getImage() { return image; }
    public void setReplyCount(int replyCount) { this.replyCount = replyCount; }
}