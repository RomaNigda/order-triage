package org.example.ordertriage.config;

import java.net.URI;
import java.time.Duration;

import io.modelcontextprotocol.modern.client.McpClient;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import io.modelcontextprotocol.modern.client.transport.HttpClientMcpTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class McpClientConfiguration {

    @Bean
    McpSyncClient orderMcpClient(
            @Value("${triage.mcp.endpoint}") URI endpoint,
            @Value("${triage.mcp.timeout}") Duration timeout) {
        var transport = HttpClientMcpTransport.builder(endpoint).connectTimeout(timeout).build();
        return McpClient.sync(transport).roundTimeout(timeout).callTimeout(timeout).build();
    }
}
