package com.fhg.business.controller;

import com.fhg.business.dto.FeedbackRequest;
import com.fhg.business.dto.common.ApiResult;
import com.fhg.business.service.CareWorkflowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feedback")
@Tag(name = "Feedback", description = "闭环反馈接口")
public class FeedbackController {

    private final CareWorkflowService careWorkflowService;

    public FeedbackController(CareWorkflowService careWorkflowService) {
        this.careWorkflowService = careWorkflowService;
    }

    @PostMapping
    @Operation(summary = "提交反馈")
    public ResponseEntity<ApiResult<?>> submitFeedback(@Valid @RequestBody FeedbackRequest request) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.submitFeedback(request)));
    }

    @GetMapping("/advice/{adviceId}")
    @Operation(summary = "按建议查询反馈")
    public ResponseEntity<ApiResult<?>> getFeedbackByAdvice(@PathVariable String adviceId) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.getFeedbackByAdvice(adviceId)));
    }

    @GetMapping("/case/{caseId}")
    @Operation(summary = "按病例查询反馈")
    public ResponseEntity<ApiResult<?>> getFeedbackByCase(@PathVariable String caseId) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.getFeedbackByCase(caseId)));
    }
}
