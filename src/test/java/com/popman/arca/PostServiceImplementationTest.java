package com.popman.arca;

import com.popman.arca.dto.v1.post.PostCreateResponse;
import com.popman.arca.dto.v1.post.PostRequest;
import com.popman.arca.dto.v1.post.PostUpdateRequest;
import com.popman.arca.dto.v1.post.PostUpdateResponse;
import com.popman.arca.entity.Department;
import com.popman.arca.entity.Post;
import com.popman.arca.entity.Subject;
import com.popman.arca.entity.User;
import com.popman.arca.repository.DepartmentRepository;
import com.popman.arca.repository.PostRepository;
import com.popman.arca.repository.PostIdentityRepository;
import com.popman.arca.entity.PostIdentity;
import com.popman.arca.repository.SubjectRepository;
import com.popman.arca.repository.UserRepository;
import com.popman.arca.service.impl.PostServiceImplementation;
import com.popman.arca.service.impl.VoteServiceImplementation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostServiceImplementationTest {
    @Mock
    private PostRepository postRepository;
    @Mock
    private PostIdentityRepository postIdentityRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private SubjectRepository subjectRepository;
    @Mock
    private VoteServiceImplementation voteServiceImplementation;

    @InjectMocks
    private PostServiceImplementation postService;

    @Mock private com.popman.arca.service.audit.AuditService audit;

    @Test
    void createUsesAuthenticatedActorAndReturnsBothIds() {
        User actor = new User();
        actor.setId(7L);
        Department department = new Department();
        department.setId(3L);
        PostRequest request = new PostRequest();
        request.setUserId(999L);
        request.setDepartmentId(3L);
        request.setTitle("Title");
        request.setContent("Content");

        when(userRepository.findById(7L)).thenReturn(Optional.of(actor));
        when(departmentRepository.findById(3L)).thenReturn(Optional.of(department));
        when(postIdentityRepository.saveAndFlush(any(PostIdentity.class))).thenAnswer(invocation -> {
            PostIdentity identity = invocation.getArgument(0);
            identity.setId(12);
            return identity;
        });
        when(postRepository.save(any(Post.class))).thenAnswer(invocation -> {
            Post saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });

        PostCreateResponse response = postService.createPostV1(request, 7L, false);

        ArgumentCaptor<Post> postCaptor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).save(postCaptor.capture());
        assertEquals(7L, postCaptor.getValue().getUserId());
        assertEquals(false, postCaptor.getValue().isAnnouncement());
        assertEquals(42L, response.getId());
        assertEquals(12, response.getPostId());
        assertEquals(7L, response.getUserId());
    }

    @Test
    void createRejectsNonAdminAnnouncementWithForbidden() {
        PostRequest request = new PostRequest();
        request.setDepartmentId(3L);
        request.setTitle("Notice");
        request.setContent("Announcement body");
        request.setIsAnnouncement(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> postService.createPostV1(request, 7L, false));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(postRepository, never()).save(any());
    }

    @Test
    void createAllowsAdminStandaloneAnnouncementWithAnnouncementTagOrNull() {
        User admin = new User();
        admin.setId(1L);
        Department department = new Department();
        department.setId(3L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(departmentRepository.findById(3L)).thenReturn(Optional.of(department));
        when(postIdentityRepository.saveAndFlush(any(PostIdentity.class))).thenAnswer(invocation -> {
            PostIdentity identity = invocation.getArgument(0);
            identity.setId(25);
            return identity;
        });
        when(postRepository.save(any(Post.class))).thenAnswer(invocation -> {
            Post saved = invocation.getArgument(0);
            saved.setId(99L);
            return saved;
        });

        for (String tag : new String[]{null, "", "ANNOUNCEMENT", "announcement"}) {
            PostRequest request = new PostRequest();
            request.setDepartmentId(3L);
            request.setTitle("Notice");
            request.setContent("Announcement body");
            request.setIsAnnouncement(true);
            request.setPostTag(tag);

            PostCreateResponse response = postService.createPostV1(request, 1L, true);
            assertEquals(99L, response.getId());
        }

        ArgumentCaptor<Post> captor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository, org.mockito.Mockito.times(4)).save(captor.capture());
        for (Post saved : captor.getAllValues()) {
            assertEquals(true, saved.isAnnouncement());
            assertEquals(0, saved.getSubjects().size());
        }
        verify(subjectRepository, never()).findById(any());
    }

    @Test
    void createAllowsAdminAnnouncementWithCourseSubject() {
        User admin = new User();
        admin.setId(1L);
        Department department = new Department();
        department.setId(3L);
        Subject subject = new Subject();
        subject.setId(5L);
        subject.setName("CS 101");
        subject.setListDepartments(java.util.List.of(department));

        PostRequest request = new PostRequest();
        request.setDepartmentId(3L);
        request.setTitle("Exam Notice");
        request.setContent("Exam moved to Friday");
        request.setIsAnnouncement(true);
        request.setPostTag("5");

        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(departmentRepository.findById(3L)).thenReturn(Optional.of(department));
        when(subjectRepository.findById(5L)).thenReturn(Optional.of(subject));
        when(postIdentityRepository.saveAndFlush(any(PostIdentity.class))).thenAnswer(invocation -> {
            PostIdentity identity = invocation.getArgument(0);
            identity.setId(26);
            return identity;
        });
        when(postRepository.save(any(Post.class))).thenAnswer(invocation -> {
            Post saved = invocation.getArgument(0);
            saved.setId(100L);
            return saved;
        });

        postService.createPostV1(request, 1L, true);

        ArgumentCaptor<Post> captor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).save(captor.capture());
        assertEquals(true, captor.getValue().isAnnouncement());
        assertEquals(Set.of(subject), captor.getValue().getSubjects());
    }

    @Test
    void createRejectsAnnouncementTagOnNonAnnouncementPost() {
        User user = new User();
        user.setId(7L);
        Department department = new Department();
        department.setId(3L);
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(departmentRepository.findById(3L)).thenReturn(Optional.of(department));
        when(postIdentityRepository.saveAndFlush(any(PostIdentity.class))).thenAnswer(invocation -> {
            PostIdentity identity = invocation.getArgument(0);
            identity.setId(27);
            return identity;
        });

        PostRequest request = new PostRequest();
        request.setDepartmentId(3L);
        request.setTitle("Regular");
        request.setContent("Regular body");
        request.setPostTag("ANNOUNCEMENT");

        assertThrows(IllegalArgumentException.class, () -> postService.createPostV1(request, 7L, false));
        verify(postRepository, never()).save(any());
    }

    @Test
    void updatePreservesAnnouncementFlagAndSupportsAnnouncementTag() {
        Subject subject = new Subject();
        subject.setId(2L);
        Post current = approvedPost(4L, 1L);
        current.setAnnouncement(true);
        current.setSubjects(new HashSet<>(Set.of(subject)));

        when(postRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(current));
        when(postRepository.findMaxVersionByPostId(20)).thenReturn(1);
        when(postRepository.save(any(Post.class))).thenAnswer(invocation -> {
            Post saved = invocation.getArgument(0);
            saved.setId(5L);
            return saved;
        });

        PostUpdateRequest updateRequest = new PostUpdateRequest();
        updateRequest.setPostTag("ANNOUNCEMENT");
        postService.updatePostV1(updateRequest, 4L, 1L, true);

        ArgumentCaptor<Post> captor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).save(captor.capture());
        assertEquals(true, captor.getValue().isAnnouncement());
        assertEquals(0, captor.getValue().getSubjects().size());
    }

    @Test
    void getPostMapsAnnouncementFlagAndStandalonePostTag() {
        Post standalone = approvedPost(10L, 1L);
        standalone.setAnnouncement(true);
        standalone.setSubjects(new HashSet<>());
        when(postRepository.findById(10L)).thenReturn(Optional.of(standalone));

        var standaloneResponse = postService.getPostV1(10L, 1L, true);
        assertEquals(true, standaloneResponse.getIsAnnouncement());
        assertEquals("ANNOUNCEMENT", standaloneResponse.getPostTag());
        assertEquals(0, standaloneResponse.getSubjects().size());

        Subject subject = new Subject();
        subject.setId(5L);
        subject.setName("CS 101");
        Post courseAnnouncement = approvedPost(11L, 1L);
        courseAnnouncement.setAnnouncement(true);
        courseAnnouncement.setSubjects(new HashSet<>(Set.of(subject)));
        when(postRepository.findById(11L)).thenReturn(Optional.of(courseAnnouncement));

        var courseResponse = postService.getPostV1(11L, 1L, true);
        assertEquals(true, courseResponse.getIsAnnouncement());
        assertEquals("CS 101", courseResponse.getPostTag());
        assertEquals(1, courseResponse.getSubjects().size());
    }

    @Test
    void updateChecksOwnerAndCopiesSubjectsToNewVersion() {
        Subject subject = new Subject();
        subject.setId(2L);
        Set<Subject> originalSubjects = new HashSet<>();
        originalSubjects.add(subject);
        Post current = approvedPost(4L, 7L);
        current.setSubjects(originalSubjects);

        when(postRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(current));
        when(postRepository.findMaxVersionByPostId(20)).thenReturn(1);
        when(postRepository.save(any(Post.class))).thenAnswer(invocation -> {
            Post saved = invocation.getArgument(0);
            saved.setId(5L);
            return saved;
        });

        PostUpdateResponse response = postService.updatePostV1(new PostUpdateRequest(), 4L, 7L, false);

        ArgumentCaptor<Post> postCaptor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).save(postCaptor.capture());
        Post newVersion = postCaptor.getValue();
        assertNotSame(originalSubjects, newVersion.getSubjects());
        assertEquals(originalSubjects, newVersion.getSubjects());
        assertEquals(5L, response.getId());
        assertEquals(20, response.getPostId());
        assertEquals(2, response.getVersion());
        assertEquals("PENDING_APPROVAL", response.getStatus());
    }

    @Test
    void updateRejectsNonOwnerBeforeCreatingVersion() {
        when(postRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(approvedPost(4L, 7L)));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> postService.updatePostV1(new PostUpdateRequest(), 4L, 8L, false));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verify(postRepository, never()).findMaxVersionByPostId(any());
    }

    @Test
    void ownerPassesDeleteAccessValidation() {
        when(postRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(approvedPost(4L, 7L)));

        assertDoesNotThrow(() -> postService.validateDeleteAccessV1(4L, 7L, false));
    }

    private Post approvedPost(Long rowId, Long userId) {
        Post post = new Post();
        post.setId(rowId);
        post.setPost_id(20);
        post.setVersion(1);
        post.setTitle("Title");
        post.setContent("Content");
        post.setStatus("APPROVED");
        post.setUserId(userId);
        post.setDepartmentId(3L);
        post.setIsLatestVersion(true);
        return post;
    }
}
