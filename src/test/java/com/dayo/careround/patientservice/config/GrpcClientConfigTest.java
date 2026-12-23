package com.dayo.careround.patientservice.config;

import com.dayo.careround.roundservice.grpc.DischargeNoteRequest;
import com.dayo.careround.roundservice.grpc.DischargeNoteResponse;
import com.dayo.careround.roundservice.grpc.DischargeNoteServiceGrpc;
import io.grpc.ConnectivityState;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.InsecureServerCredentials;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Server;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GrpcClientConfigTest {

    @Test
    void theChannelDropsItsBackoffSoTheFirstCallAfterAnOutageSucceeds() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        ManagedChannelBuilder<?> builder = Grpc.newChannelBuilder("localhost:" + port, InsecureChannelCredentials.create())
                .defaultLoadBalancingPolicy("round_robin"); // the starter's default
        new GrpcClientConfig().roundServiceChannelConfigurer().accept(builder, "round-service");
        ManagedChannel channel = builder.build();
        Server server = null;
        try {
            assertThatThrownBy(() -> call(channel)).isInstanceOf(StatusRuntimeException.class); // down: refused

            Instant limit = Instant.now().plus(Duration.ofSeconds(10));
            while (channel.getState(false) != ConnectivityState.IDLE && Instant.now().isBefore(limit)) {
                Thread.sleep(50);
            }
            assertThat(channel.getState(false)).isEqualTo(ConnectivityState.IDLE);

            server = Grpc.newServerBuilderForPort(port, InsecureServerCredentials.create())
                    .addService(new DischargeNoteServiceGrpc.DischargeNoteServiceImplBase() {
                        @Override
                        public void hasCommittedDischargeNote(DischargeNoteRequest r, StreamObserver<DischargeNoteResponse> o) {
                            o.onNext(DischargeNoteResponse.newBuilder().setFound(true).build());
                            o.onCompleted();
                        }
                    }).build().start();
            assertThat(call(channel).getFound()).isTrue();
        } finally {
            channel.shutdownNow();
            if (server != null) server.shutdownNow();
        }
    }

    private static DischargeNoteResponse call(ManagedChannel channel) {
        return DischargeNoteServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS)
                .hasCommittedDischargeNote(DischargeNoteRequest.getDefaultInstance());
    }
}
