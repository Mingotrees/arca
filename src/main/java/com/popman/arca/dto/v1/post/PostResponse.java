package com.popman.arca.dto.v1.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.popman.arca.dto.v1.file.FileResponse;

import java.time.LocalDateTime;
import java.util.List;

public class PostResponse {
    private Long id;
    private Integer postId;
    private Integer version;
    private String title;
    @io.swagger.v3.oas.annotations.media.Schema(description = "Sanitized post body HTML fragment, including for legacy revisions. Use only in an HTML element body.")
    private String content;
    private String status;
    private Long userId;
    private String firstName;
    private String lastName;
    private Long departmentId;
    private String departmentName;

    private String postTag;
    private List<PostSubjectResponse> subjects;
    private String rejectionReason;
    @JsonProperty("is_latest_version")
    private Boolean isLatestVersion;
    @JsonProperty("is_announcement")
    private Boolean isAnnouncement = false;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private Integer upvoteCount;
    private Integer downvoteCount;
    private List<FileResponse> files;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Ordered links belonging to this version; empty array for none")
    private List<PostLinkResponse> links = List.of();
    public List<PostLinkResponse> getLinks() { return links; }
    public void setLinks(List<PostLinkResponse> links) { this.links = links; }

    public PostResponse() {}

    public Integer getUpvoteCount() {
        return upvoteCount;
    }

    public void setUpvoteCount(Integer upvoteCount) {
        this.upvoteCount = upvoteCount;
    }

    public Integer getDownvoteCount() {
        return downvoteCount;
    }

    public void setDownvoteCount(Integer downvoteCount) {
        this.downvoteCount = downvoteCount;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getPostId() {
        return postId;
    }

    public void setPostId(Integer postId) {
        this.postId = postId;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public Long getDepartmentId() {
        return departmentId;
    }

    public void setDepartmentId(Long departmentId) {
        this.departmentId = departmentId;
    }

    public String getDepartmentName() {
        return departmentName;
    }

    public void setDepartmentName(String departmentName) {
        this.departmentName = departmentName;
    }

    public String getPostTag() {
        return postTag;
    }

    public void setPostTag(String postTag) {
        this.postTag = postTag;
    }

    public List<PostSubjectResponse> getSubjects() {
        return subjects;
    }

    public void setSubjects(List<PostSubjectResponse> subjects) {
        this.subjects = subjects;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }

    @JsonProperty("is_latest_version")
    public Boolean getIsLatestVersion() {
        return isLatestVersion;
    }

    @JsonProperty("is_latest_version")
    public void setIsLatestVersion(Boolean latestVersion) {
        isLatestVersion = latestVersion;
    }

    @JsonProperty("is_announcement")
    public Boolean getIsAnnouncement() {
        return isAnnouncement;
    }

    @JsonProperty("is_announcement")
    public void setIsAnnouncement(Boolean announcement) {
        isAnnouncement = announcement;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<FileResponse> getFiles() {
        return files;
    }

    public void setFiles(List<FileResponse> files) {
        this.files = files;
    }
}
