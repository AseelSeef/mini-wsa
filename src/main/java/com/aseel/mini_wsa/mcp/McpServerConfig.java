package com.aseel.mini_wsa.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aseel.mini_wsa.agent.SecurityAnalyticsTools;

@Configuration
public class McpServerConfig {

    @Bean
    public ToolCallbackProvider securityAnalyticsToolProvider(SecurityAnalyticsTools tools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(tools)
                .build();
    }
}