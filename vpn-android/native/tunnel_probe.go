package main

import (
	"context"
	"crypto/tls"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptrace"
	"net/netip"
	"slices"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
)

// Match the Full app alternatives without leaving the selected tunnel. A single
// blocked check must not prevent otherwise usable protected playback.
var tunnelProbeChecks = [...]string{
	"https://www.gstatic.com/generate_204",
	"https://cp.cloudflare.com/generate_204",
	"https://1.1.1.1/cdn-cgi/trace",
}

const tunnelProbeBodyLimit = 2048
const probeOK = "ok"

var tunnelProbeLabels = [...]string{"gstatic", "cloudflare", "trace"}

const (
	probePending uint32 = iota
	probeDial
	probeTLS
	probeHeaders
	probeBody
	probeDone
)

var probePhaseNames = [...]string{"pending", "dial", "tls", "headers", "body", "done"}

type probePhaseKey struct{}

type probeCheckState struct {
	phase         atomic.Uint32
	finishedPhase uint32
	outcome       string // Terminal values are written by one worker; read after workers.Wait.
}

type probeReport struct {
	summary string
	checks  string
}

// The JNI wire contains fixed labels and allowlisted tokens only. A successful
// probe remains exactly "ok"; no diagnostic text can authorize readiness.
func (r probeReport) wire() string {
	if r.summary == probeOK {
		return probeOK
	}
	if !probeSummaryAllowed(r.summary) {
		return "unavailable"
	}
	if r.checks == "" {
		return r.summary
	}
	if len(r.summary)+len(r.checks)+1 > 256 || !probeChecksAllowed(r.checks) {
		return "unavailable"
	}
	return r.summary + "|" + r.checks
}

func probeChecksAllowed(checks string) bool {
	parts := strings.Split(checks, ",")
	if len(parts) != len(tunnelProbeLabels) {
		return false
	}
	for index, part := range parts {
		detail, found := strings.CutPrefix(part, tunnelProbeLabels[index]+":")
		if !found {
			return false
		}
		allowed := false
		for _, phase := range probePhaseNames {
			if outcome, found := strings.CutPrefix(detail, phase+"_"); found && probeOutcomeAllowed(outcome) {
				allowed = true
				break
			}
		}
		if !allowed {
			return false
		}
	}
	return true
}

func probeSummaryAllowed(summary string) bool {
	parts := strings.Split(summary, "+")
	if len(parts) == 0 || len(parts) > len(tunnelProbeChecks) {
		return false
	}
	for _, outcome := range parts {
		if !probeOutcomeAllowed(outcome) {
			return false
		}
	}
	return true
}

func probeOutcomeAllowed(outcome string) bool {
	switch outcome {
	case probeOK, "timeout", "cancelled", "dns", "connect", "tls", "io", "invalid_body", "http_status", "unavailable", "handshake_unverified":
		return true
	}
	if len(outcome) == len("http_100") && strings.HasPrefix(outcome, "http_") {
		status, err := strconv.Atoi(outcome[len("http_"):])
		return err == nil && status >= 100 && status <= 999
	}
	return false
}

// Only fixed, non-identifying outcomes from the existing checks enter a report.
func probeHTTPS(parent context.Context, transport *http.Transport) string {
	return probeHTTPSReport(parent, transport).summary
}

func probeHTTPSReport(parent context.Context, transport *http.Transport) probeReport {
	if transport == nil || transport.DialContext == nil || transport.DialTLS != nil || transport.DialTLSContext != nil {
		return probeReport{summary: "unavailable"}
	}
	ctx, cancel := context.WithCancel(parent)
	// net/http detaches request cancellation while establishing reusable pooled
	// connections. Own this small pool and bind its existing private dialer to the
	// probe deadline as well, without canceling or draining playback connections.
	checks := transport.Clone()
	checks.Proxy = nil
	checks.DialTLS, checks.DialTLSContext = nil, nil
	checks.DisableKeepAlives = true
	checks.DialContext = func(parent context.Context, network, address string) (net.Conn, error) {
		dialCtx, dialCancel := context.WithCancel(parent)
		stop := context.AfterFunc(ctx, dialCancel)
		defer stop()
		defer dialCancel()
		if ctx.Err() != nil {
			dialCancel()
		}
		if phase, ok := parent.Value(probePhaseKey{}).(*atomic.Uint32); ok && dialCtx.Err() == nil {
			phase.Store(probeDial)
		}
		connection, err := transport.DialContext(dialCtx, network, address)
		if err != nil {
			if connection != nil {
				connection.Close()
			}
			return nil, err
		}
		if err = ctx.Err(); err != nil {
			connection.Close()
			return nil, err
		}
		// Connection setup (including TLS) also outlives request cancellation in
		// net/http. This connection belongs only to the probe, so close it when
		// the shared context ends, including a losing TLS handshake.
		return &probeConnection{Conn: connection, stop: context.AfterFunc(ctx, func() { connection.Close() })}, nil
	}
	var workers sync.WaitGroup
	defer func() {
		cancel()
		workers.Wait()
		checks.CloseIdleConnections()
	}()
	results := make(chan string, len(tunnelProbeChecks))
	states := make([]probeCheckState, len(tunnelProbeChecks))
	for index, address := range tunnelProbeChecks {
		workers.Add(1)
		go func() {
			defer workers.Done()
			state := &states[index]
			state.outcome = probeAnswer(ctx, checks, address, &state.phase)
			if state.outcome == probeOK {
				state.phase.Store(probeDone)
			}
			state.finishedPhase = state.phase.Load()
			results <- state.outcome
		}()
	}
	var failures []string
collect:
	for range tunnelProbeChecks {
		select {
		case <-ctx.Done():
			failures = append(failures, probeContextDetail(ctx.Err()))
			break collect
		case answered := <-results:
			if answered == probeOK {
				if ctx.Err() == nil {
					return probeReport{summary: probeOK}
				}
				answered = probeContextDetail(ctx.Err())
			}
			failures = append(failures, answered)
		}
	}
	// Cancellation owns the existing private connections. Join those same bounded
	// workers before reading their terminal stages, including at the deadline.
	// No extra endpoint, retry, transport or wait budget is introduced.
	cancel()
	workers.Wait()
	var details []string
	for index := range states {
		state := &states[index]
		phase := state.finishedPhase
		if phase >= uint32(len(probePhaseNames)) || !probeOutcomeAllowed(state.outcome) {
			return probeReport{summary: "unavailable"}
		}
		details = append(details, tunnelProbeLabels[index]+":"+probePhaseNames[phase]+"_"+state.outcome)
	}
	slices.Sort(failures)
	return probeReport{summary: strings.Join(slices.Compact(failures), "+"), checks: strings.Join(details, ",")}
}

type probeConnection struct {
	net.Conn
	stop func() bool
}

func (c *probeConnection) Close() error {
	c.stop()
	return c.Conn.Close()
}

func probeContextDetail(err error) string {
	if errors.Is(err, context.DeadlineExceeded) {
		return "timeout"
	}
	return "cancelled"
}

func probeAnswer(ctx context.Context, transport *http.Transport, address string, phase *atomic.Uint32) string {
	// The private dialer can return plain errors. Record whether TLS started or
	// completed to distinguish connection and handshake failures without error text.
	var tlsStarted, tlsCompleted atomic.Bool
	trace := &httptrace.ClientTrace{
		TLSHandshakeStart: func() { tlsStarted.Store(true); phase.Store(probeTLS) },
		TLSHandshakeDone: func(_ tls.ConnectionState, err error) {
			tlsCompleted.Store(err == nil)
			if err == nil {
				phase.Store(probeHeaders)
			}
		},
	}
	ctx = context.WithValue(ctx, probePhaseKey{}, phase)
	ctx = httptrace.WithClientTrace(ctx, trace)
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, address, nil)
	if err != nil || request.URL.Scheme != "https" {
		return "unavailable"
	}
	// RoundTrip deliberately does not follow redirects. The supplied transport is
	// always the VPN netstack transport, including HTTPS in HTTP-only stream mode.
	response, err := transport.RoundTrip(request)
	if err != nil {
		var dnsErr *net.DNSError
		var netErr net.Error
		switch {
		case ctx.Err() != nil:
			return probeContextDetail(ctx.Err())
		case errors.As(err, &dnsErr):
			return "dns"
		case errors.As(err, &netErr) && netErr.Timeout():
			return "timeout"
		case !tlsStarted.Load():
			return "connect"
		case !tlsCompleted.Load():
			return "tls"
		default:
			return "io"
		}
	}
	defer response.Body.Close()
	if strings.HasSuffix(request.URL.Path, "/generate_204") {
		if response.StatusCode == http.StatusNoContent {
			return probeOK
		}
		return probeHTTPStatus(response.StatusCode)
	}
	if response.StatusCode != http.StatusOK {
		return probeHTTPStatus(response.StatusCode)
	}
	phase.Store(probeBody)
	body, err := io.ReadAll(io.LimitReader(response.Body, tunnelProbeBodyLimit+1))
	if err != nil {
		if ctx.Err() != nil {
			return probeContextDetail(ctx.Err())
		}
		return "io"
	}
	if len(body) > tunnelProbeBodyLimit {
		return "invalid_body"
	}
	for _, line := range strings.Split(string(body), "\n") {
		if value, found := strings.CutPrefix(strings.TrimSuffix(line, "\r"), "ip="); found {
			address, err := netip.ParseAddr(value)
			if err == nil && address.Zone() == "" && !address.IsUnspecified() && !address.IsMulticast() {
				return probeOK
			}
			return "invalid_body"
		}
	}
	return "invalid_body"
}

func probeHTTPStatus(status int) string {
	if status >= 100 && status <= 999 {
		return "http_" + strconv.Itoa(status)
	}
	return "http_status"
}
