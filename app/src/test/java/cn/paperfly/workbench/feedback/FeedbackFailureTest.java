package cn.paperfly.workbench.feedback;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;
import org.junit.Test;
import static org.junit.Assert.*;

public class FeedbackFailureTest {
    @Test public void visibleMessagesNeverEchoTransportDetails() {
        for (Exception cause : new Exception[]{new UnknownHostException("private-host"),
                new ConnectException("private-host"), new NoRouteToHostException("private-host"),
                new SSLException("private-host"), new IOException("private-host")}) {
            String message = FeedbackFailure.submission(cause);
            assertFalse(message.contains("private-host"));
            assertTrue(message.contains("草稿已保留"));
        }
        assertTrue(FeedbackFailure.submission(new UnknownHostException()).contains("无法连接"));
        assertTrue(FeedbackFailure.submission(new SSLException("")).contains("安全连接"));
    }

    @Test public void uncertainDeliveryAdvisesCheckingHistoryBeforeRetryingTheSameDraft() {
        for (Exception cause : new Exception[]{new SocketTimeoutException(),new IOException(),
                new FeedbackClient.ResponseError(302), new FeedbackClient.ResponseError(408),
                new FeedbackClient.ResponseError(503)}) {
            String message = FeedbackFailure.submission(cause);
            assertTrue(message.contains("我的反馈"));
            assertTrue(message.contains("原内容重试"));
            assertFalse(message.contains("未发送"));
        }
    }

    @Test public void rejectedAndRateLimitedRequestsAreDistinct() {
        assertTrue(response(429).contains("次数过多"));
        assertTrue(response(409).contains("已有记录"));
        assertFalse(response(409).contains("已提交"));
        assertTrue(response(400).contains("检查内容"));
        assertTrue(response(413).contains("检查内容"));
        assertTrue(response(403).contains("403"));
        assertTrue(response(503).contains("503"));
    }

    private String response(int code) {
        return FeedbackFailure.submission(new FeedbackClient.ResponseError(code));
    }
}
