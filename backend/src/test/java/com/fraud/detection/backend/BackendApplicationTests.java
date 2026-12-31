package com.fraud.detection.backend;

import com.fraud.detection.backend.common.Constant;
import com.fraud.detection.backend.model.dto.request.AlertStatusUpdateRequest;
import com.fraud.detection.backend.model.dto.response.AlertSummaryResponse;
import com.fraud.detection.backend.model.entity.Alert;
import com.fraud.detection.backend.repository.AlertRepository;
import com.fraud.detection.backend.service.AlertService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class BackendApplicationTests {

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private FilterChainProxy springSecurityFilterChain;

	@Autowired
	private AlertRepository alertRepository;

	@Autowired
	private AlertService alertService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
				.addFilters(springSecurityFilterChain)
				.build();
	}

	@Test
	void contextLoads() {
	}

	@Test
	void loginPageRendersCsrfInputForSessionFrontend() throws Exception {
		mockMvc.perform(get("/login"))
				.andExpect(status().isOk())
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("X-Frame-Options", "DENY"))
				.andExpect(content().string(containsString("name=\"_csrf\"")));
	}

	@Test
	void unauthenticatedApiRequestReturnsUnauthorizedInsteadOfLoginHtml()
			throws Exception {
		mockMvc.perform(get("/api/auth/me"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@Transactional
	void updatingAlertFromNewToReviewingPersistsDangXemInOracle() {
		List<Alert> newAlerts = alertRepository.findByStatusOrderByCreatedAtDesc(Constant.ALERT_STATUS_NEW);
		if (newAlerts.isEmpty()) {
			return;
		}
		Long alertId = newAlerts.get(0).getId();
		AlertSummaryResponse updated = alertService.updateAlertStatus(
				alertId,
				new AlertStatusUpdateRequest(Constant.ALERT_STATUS_REVIEWING),
				false
		);
		assertEquals(Constant.ALERT_STATUS_REVIEWING, updated.status());
		Alert reloaded = alertRepository.findById(alertId).orElseThrow();
		assertEquals(Constant.ALERT_STATUS_REVIEWING, reloaded.getStatus());
	}
}
