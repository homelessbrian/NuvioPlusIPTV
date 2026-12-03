package main

import (
	"context"
	"errors"
	"io"
	"net"
	"net/http"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

func TestProbePhaseReportCapturesAllDeadlineResultsInStableLabelOrder(t *testing.T) {
	var active atomic.Int32
	transport := probeFixture(t, nil, func(ctx context.Context, _ string) error {
		active.Add(1)
		defer active.Add(-1)
		<-ctx.Done()
		return ctx.Err()
	})
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()
	report := probeHTTPSReport(ctx, transport)
	want := "timeout|gstatic:dial_timeout,cloudflare:dial_timeout,trace:dial_timeout"
	if report.wire() != want {
		t.Fatalf("incomplete or reordered deadline report: %q", report.wire())
	}
	deadline := time.Now().Add(time.Second)
	for active.Load() != 0 && time.Now().Before(deadline) {
		time.Sleep(time.Millisecond)
	}
	if active.Load() != 0 {
		t.Fatal("deadline left an owned dialer active")
	}
}

func TestProbePhaseReportDistinguishesDialTLSAndBodyWithoutPrivateText(t *testing.T) {
	base := probeFixture(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
		_, _ = io.WriteString(w, "ip=private-body-must-not-be-reported\n")
		w.(http.Flusher).Flush()
		<-r.Context().Done()
	}, nil)
	transport := base.Clone()
	transport.DialContext = func(ctx context.Context, network, address string) (net.Conn, error) {
		switch address {
		case "www.gstatic.com:443":
			<-ctx.Done()
			return nil, ctx.Err()
		case "cp.cloudflare.com:443":
			client, server := net.Pipe()
			t.Cleanup(func() { server.Close() })
			return client, nil // TLS receives no reply; existing owned cancellation closes it.
		default:
			return base.DialContext(ctx, network, address)
		}
	}
	t.Cleanup(transport.CloseIdleConnections)
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()
	report := probeHTTPSReport(ctx, transport)
	want := "timeout|gstatic:dial_timeout,cloudflare:tls_timeout,trace:body_timeout"
	if report.wire() != want {
		t.Fatalf("wrong protected request phases: %q", report.wire())
	}
	for _, forbidden := range []string{"https", "1.1.1.1", "private", "generate_204", "/"} {
		if strings.Contains(report.wire(), forbidden) {
			t.Fatalf("probe report contains non-allowlisted identifier: %q", report.wire())
		}
	}
}

func TestProbePhaseReportJoinsCancelledHeaderWorkersBeforeReturning(t *testing.T) {
	started := make(chan struct{}, len(tunnelProbeChecks))
	var active atomic.Int32
	transport := probeFixture(t, func(_ http.ResponseWriter, r *http.Request) {
		active.Add(1)
		defer active.Add(-1)
		started <- struct{}{}
		<-r.Context().Done()
	}, nil)
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	done := make(chan probeReport, 1)
	go func() { done <- probeHTTPSReport(ctx, transport) }()
	for range tunnelProbeChecks {
		select {
		case <-started:
		case <-time.After(time.Second):
			t.Fatal("protected header requests did not start")
		}
	}
	cancel()
	select {
	case report := <-done:
		want := "cancelled|gstatic:headers_cancelled,cloudflare:headers_cancelled,trace:headers_cancelled"
		if report.wire() != want {
			t.Fatalf("missing cancelled worker phase: %q", report.wire())
		}
	case <-time.After(time.Second):
		t.Fatal("cancelled report did not retire within its existing request lifetime")
	}
	deadline := time.Now().Add(time.Second)
	for active.Load() != 0 && time.Now().Before(deadline) {
		time.Sleep(time.Millisecond)
	}
	if active.Load() != 0 {
		t.Fatal("cancelled protected handlers did not retire")
	}
}

func TestProbePhaseReportRejectsIdentifiersAndKeepsSuccessWireExact(t *testing.T) {
	valid := "gstatic:dial_dns,cloudflare:tls_tls,trace:body_invalid_body"
	for _, checks := range []string{
		"https://private.example/secret", strings.Replace(valid, "gstatic", "192.0.2.7", 1),
		strings.Replace(valid, "dial_dns", "dial_private-token", 1), valid + ",trace:done_ok",
	} {
		if got := (probeReport{summary: "timeout", checks: checks}).wire(); got != "unavailable" {
			t.Fatalf("untrusted native diagnostics escaped: %q", got)
		}
	}
	if got := (probeReport{summary: "failure https://private.example", checks: valid}).wire(); got != "unavailable" {
		t.Fatalf("untrusted native summary escaped: %q", got)
	}
	if got := (probeReport{summary: probeOK, checks: valid}).wire(); got != probeOK {
		t.Fatalf("success must stay exact ok: %q", got)
	}
}

func TestProbePhaseReportAlreadyCancelledNeverClaimsADial(t *testing.T) {
	var dials atomic.Int32
	transport := privateTransport(func(context.Context, string, string) (net.Conn, error) {
		dials.Add(1)
		return nil, errors.New("private endpoint")
	})
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	report := probeHTTPSReport(ctx, transport)
	want := "cancelled|gstatic:pending_cancelled,cloudflare:pending_cancelled,trace:pending_cancelled"
	if report.wire() != want || dials.Load() != 0 {
		t.Fatalf("cancelled request claimed network work: %q dials=%d", report.wire(), dials.Load())
	}
}

func TestProbeDetailedWireStillRequiresTheOriginalHandshakeGate(t *testing.T) {
	tunnel, _ := testProxy(t, nil)
	tunnel.transport.CloseIdleConnections()
	tunnel.transport = probeFixture(t, func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	}, nil)
	if got := tunnel.probeDetailed(); got != "handshake_unverified" {
		t.Fatalf("detailed JNI path bypassed WireGuard verification: %q", got)
	}
	tunnel.packetLink = io.NopCloser(strings.NewReader(""))
	if got := tunnel.probeDetailed(); got != probeOK {
		t.Fatalf("successful detailed JNI path must stay exact ok: %q", got)
	}
}
