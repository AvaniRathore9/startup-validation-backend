package com.mycompany.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.mycompany.Repository.AnalysisJobRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.dto.report.MarketReportRequest;
import com.mycompany.dto.report.MarketReportResponse;
import com.mycompany.entity.AnalysisJob;
import com.mycompany.entity.User;
import com.mycompany.service.report.MarketReportService;

@Service
public class AnalysisJobService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisJobService.class);

    private final AnalysisJobRepository jobRepository;
    private final UserRepository userRepository;
    private final MarketReportService marketReportService;
    private final NotificationService notificationService;
    private final ExecutorService workerPool = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "fc-analysis-worker");
        t.setDaemon(true);
        return t;
    });

    public AnalysisJobService(AnalysisJobRepository jobRepository,
                              UserRepository userRepository,
                              MarketReportService marketReportService,
                              NotificationService notificationService) {
        this.jobRepository = jobRepository;
        this.userRepository = userRepository;
        this.marketReportService = marketReportService;
        this.notificationService = notificationService;
    }

    public AnalysisJob enqueueJob(User user, MarketReportRequest request) {
        AnalysisJob job = new AnalysisJob();
        job.setUserId(user.getId());
        job.setIdeaId(request.getIdeaId());
        job.setIdeaName(request.getIdeaName() != null ? request.getIdeaName() : "Startup Idea");
        job.setTargetCity(request.getTargetCity() != null && !request.getTargetCity().isBlank()
                ? request.getTargetCity().trim() : "Bhopal");
        job.setRadiusKm(request.getRadiusKm() != null ? request.getRadiusKm() : 5);
        job.setStatus("QUEUED");
        job.setCreatedAt(LocalDateTime.now());
        AnalysisJob saved = jobRepository.save(job);

        final Long jobId = saved.getId();
        final Long userId = user.getId();
        workerPool.submit(() -> runJob(jobId, userId, request));
        return saved;
    }

    private void runJob(Long jobId, Long userId, MarketReportRequest request) {
        AnalysisJob job = jobRepository.findById(jobId).orElse(null);
        User user = userRepository.findById(userId).orElse(null);
        if (job == null || user == null) {
            return;
        }

        try {
            job.setStatus("RUNNING");
            jobRepository.save(job);

            MarketReportResponse report = marketReportService.generateReport(user, request);
            job.setStatus("COMPLETED");
            job.setReportId(report.getReportId());
            job.setCompletedAt(LocalDateTime.now());
            jobRepository.save(job);

            notificationService.notifyUser(
                    user,
                    "REPORT_READY",
                    "Analysis Completed",
                    "Your report \"" + report.getReportTitle() + "\" is ready to view.",
                    "REPORT",
                    String.valueOf(report.getReportId())
            );
        } catch (Exception ex) {
            log.warn("Analysis job {} failed: {}", jobId, ex.getMessage());
            job.setStatus("FAILED");
            String msg = ex.getMessage() != null ? ex.getMessage() : "Analysis failed";
            job.setErrorMessage(msg.length() > 480 ? msg.substring(0, 480) : msg);
            job.setCompletedAt(LocalDateTime.now());
            jobRepository.save(job);
        }
    }

    public List<AnalysisJob> listUserJobs(Long userId) {
        return jobRepository.findTop20ByUserIdOrderByCreatedAtDesc(userId);
    }

    public AnalysisJob getUserJob(Long jobId, Long userId) {
        return jobRepository.findByIdAndUserId(jobId, userId).orElse(null);
    }

    @PreDestroy
    public void shutdown() {
        workerPool.shutdownNow();
    }
}
