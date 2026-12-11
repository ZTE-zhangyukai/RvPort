package cn.rvport.backend.ai.enhancement;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.task.TaskService;
import cn.rvport.backend.task.TaskCreateCommand;
import cn.rvport.backend.task.TaskResponse;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiEnhancementScanServiceGuardTest {

    @Test
    void createRejectsWhenNoSucceededScan() {
        var repo = mock(AiEnhancementScanRepository.class);
        var dsl = mock(DSLContext.class);
        var fetch = mock(org.jooq.Record.class);
        var pid = UUID.randomUUID();
        when(dsl.fetchOne(anyString(), org.mockito.ArgumentMatchers.<Object>any())).thenReturn(fetch);
        when(fetch.get("project_id", UUID.class)).thenReturn(pid);
        when(fetch.get("status", String.class)).thenReturn("FAILED");
        var service = new AiEnhancementScanService(repo, mock(TaskService.class), null, null, null, dsl,
                new com.fasterxml.jackson.databind.ObjectMapper(), null);
        assertThatThrownBy(() -> service.create(pid, UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).code()).isEqualTo("AI_ENHANCE_SCAN_SCAN_NOT_SUCCEEDED"));
    }

    @Test
    void createRejectsWhenAlreadyRunning() {
        var repo = mock(AiEnhancementScanRepository.class);
        var dsl = mock(DSLContext.class);
        var fetch = mock(org.jooq.Record.class);
        var pid = UUID.randomUUID();
        var scanId = UUID.randomUUID();
        when(dsl.fetchOne(anyString(), org.mockito.ArgumentMatchers.<Object>any())).thenReturn(fetch);
        when(fetch.get("project_id", UUID.class)).thenReturn(pid);
        when(fetch.get("status", String.class)).thenReturn("SUCCEEDED");
        when(fetch.get("source_revision_id")).thenReturn(null);
        when(repo.hasActiveByScanRun(scanId)).thenReturn(true);
        var service = new AiEnhancementScanService(repo, mock(TaskService.class), null, null, null, dsl,
                new com.fasterxml.jackson.databind.ObjectMapper(), null);
        assertThatThrownBy(() -> service.create(pid, scanId, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).code()).isEqualTo("AI_ENHANCE_SCAN_ALREADY_RUNNING"));
        verify(repo, never()).createRun(any(), any(), any(), any(), any(), any());
    }

    @Test
    void createHappyPathCreatesTaskAndRun() {
        var repo = mock(AiEnhancementScanRepository.class);
        var dsl = mock(DSLContext.class);
        var taskService = mock(TaskService.class);
        var fetch = mock(org.jooq.Record.class);
        var pid = UUID.randomUUID();
        var scanId = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var taskId = UUID.randomUUID();
        when(dsl.fetchOne(anyString(), org.mockito.ArgumentMatchers.<Object>any())).thenReturn(fetch);
        when(fetch.get("project_id", UUID.class)).thenReturn(pid);
        when(fetch.get("status", String.class)).thenReturn("SUCCEEDED");
        when(fetch.get("source_revision_id")).thenReturn(null);
        when(repo.hasActiveByScanRun(scanId)).thenReturn(false);
        when(taskService.create(any(TaskCreateCommand.class)))
                .thenReturn(new TaskResponse(taskId, pid, "AI_ENHANCE_SCAN",
                        cn.rvport.backend.task.TaskStatus.PENDING, 0, null, null, null, null, null, null, null, null));
        var service = new AiEnhancementScanService(repo, taskService, null, null, null, dsl,
                new com.fasterxml.jackson.databind.ObjectMapper(), null);
        var result = service.create(pid, scanId, actor);
        assertThat(result).containsKeys("taskId", "runId");
        verify(repo).createRun(any(), eq(pid), eq(scanId), eq(taskId), isNull(), eq(actor));
    }

    @Test
    void detailReturnsRunAndRejectsCrossProject() {
        var repo = mock(AiEnhancementScanRepository.class);
        var dsl = mock(DSLContext.class);
        var pid = UUID.randomUUID(); var otherPid = UUID.randomUUID(); var runId = UUID.randomUUID();
        when(repo.findRun(runId)).thenReturn(java.util.Optional.of(Map.of("id", runId, "projectId", pid)));
        var service = new AiEnhancementScanService(repo, mock(TaskService.class), null, null, null, dsl,
                new com.fasterxml.jackson.databind.ObjectMapper(), null);
        var run = service.detail(pid, runId, UUID.randomUUID(), false);
        assertThat(run).containsEntry("projectId", pid);
        assertThatThrownBy(() -> service.detail(otherPid, runId, UUID.randomUUID(), false))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).code()).isEqualTo("AI_ENHANCE_SCAN_RUN_NOT_FOUND"));
    }

    @Test
    void createRejectsUnknownScanRun() {
        var dsl = mock(DSLContext.class);
        when(dsl.fetchOne(anyString(), org.mockito.ArgumentMatchers.<Object>any())).thenReturn(null);
        var service = new AiEnhancementScanService(mock(AiEnhancementScanRepository.class), mock(TaskService.class),
                null, null, null, dsl, new com.fasterxml.jackson.databind.ObjectMapper(), null);
        assertThatThrownBy(() -> service.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).code()).isEqualTo("KB_SCAN_RUN_NOT_FOUND"));
    }

    @Test
    void createCarriesSourceRevisionIntoRun() {
        var repo = mock(AiEnhancementScanRepository.class);
        var dsl = mock(DSLContext.class);
        var taskService = mock(TaskService.class);
        var fetch = mock(org.jooq.Record.class);
        var pid = UUID.randomUUID(); var scanId = UUID.randomUUID(); var revision = UUID.randomUUID();
        var actor = UUID.randomUUID(); var taskId = UUID.randomUUID();
        when(dsl.fetchOne(anyString(), org.mockito.ArgumentMatchers.<Object>any())).thenReturn(fetch);
        when(fetch.get("project_id", UUID.class)).thenReturn(pid);
        when(fetch.get("status", String.class)).thenReturn("SUCCEEDED");
        when(fetch.get("source_revision_id")).thenReturn(revision);
        when(fetch.get("source_revision_id", UUID.class)).thenReturn(revision);
        when(repo.hasActiveByScanRun(scanId)).thenReturn(false);
        when(taskService.create(any(TaskCreateCommand.class)))
                .thenReturn(new TaskResponse(taskId, pid, "AI_ENHANCE_SCAN",
                        cn.rvport.backend.task.TaskStatus.PENDING, 0, null, null, null, null, null, null, null, null));
        var service = new AiEnhancementScanService(repo, taskService, null, null, null, dsl,
                new com.fasterxml.jackson.databind.ObjectMapper(), null);
        service.create(pid, scanId, actor);
        verify(repo).createRun(any(), eq(pid), eq(scanId), eq(taskId), eq(revision), eq(actor));
    }
}
