package status

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log"
	"time"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/svc"
)

const maxConsecutiveFailures = 10

type WatchOptions struct {

	Interval time.Duration

	Heartbeat time.Duration

	Out io.Writer

	Err io.Writer

	ClientVersion string
	ChiselVersion string

	ParentAlive func() bool
}

func Watch(ctx context.Context, l config.Layout, alive func(pid int) svc.ProcessState, opt WatchOptions) error {
	if opt.Out == nil || opt.Err == nil {
		return errors.New("status: WatchOptions 的 Out 和 Err 都不能为空")
	}
	if opt.Interval <= 0 || opt.Heartbeat <= 0 {
		return fmt.Errorf("status: Interval 和 Heartbeat 必须为正，实际 %s / %s", opt.Interval, opt.Heartbeat)
	}

	diag := log.New(opt.Err, "[status-watch] ", log.LstdFlags)
	diag.Printf("watch 已启动: interval=%s heartbeat=%s layout=%s", opt.Interval, opt.Heartbeat, l.Name)

	var tailer *logTailer
	var tailerRunID string
	logRead := func(l config.Layout, runID string) (connection string, denied int, lastError string, err error) {
		if tailer == nil || tailerRunID != runID {
			t, err := newLogTailer(runID, l)
			if err != nil {
				return "", 0, "", err
			}
			tailer, tailerRunID = t, runID
		}
		if err := tailer.poll(); err != nil {
			return "", 0, "", err
		}
		return tailer.ls.Connection, tailer.ls.Denied, tailer.ls.LastError, nil
	}

	build := func() (Snapshot, error) {
		return assemble(l, alive, opt.ClientVersion, opt.ChiselVersion, logRead)
	}
	emit := func(s Snapshot) error {
		_, err := opt.Out.Write(s.JSON())
		return err
	}

	var (
		cur        Snapshot
		have       bool
		lastOutput time.Time
		failCount  int

		lastFailReason string
	)

	snap, err := build()
	if err != nil {
		failCount, lastFailReason = 1, err.Error()
		diag.Printf("计算状态失败，等下一轮重试: %v", err)
	} else {
		if err := emit(snap); err != nil {
			return fmt.Errorf("输出状态: %w", err)
		}
		cur, have, lastOutput = snap, true, time.Now()
	}

	ticker := time.NewTicker(opt.Interval)
	defer ticker.Stop()

	for {
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-ticker.C:

			if opt.ParentAlive != nil && !opt.ParentAlive() {
				diag.Printf("父进程（拉起方）已退出，watch 结束")
				return errors.New("父进程（拉起方）已退出，status --watch 结束")
			}
			snap, err := build()
			switch {
			case err != nil:
				failCount++
				if reason := err.Error(); reason != lastFailReason {

					diag.Printf("计算状态失败（连续第 %d 次），保住上一次的输出继续跑: %v", failCount, err)
					lastFailReason = reason
				}
				if failCount >= maxConsecutiveFailures {
					return fmt.Errorf("连续 %d 次计算状态失败: %w", failCount, err)
				}

			default:
				failCount = 0
				if !have || !sameContent(cur, snap) {

					snap.StateChangedAt = time.Now().UTC().Truncate(time.Second)
					if err := emit(snap); err != nil {
						return fmt.Errorf("输出状态: %w", err)
					}
					cur, have, lastOutput = snap, true, time.Now()
				}
			}

			if have && time.Since(lastOutput) >= opt.Heartbeat {
				if err := emit(cur); err != nil {
					return fmt.Errorf("心跳输出: %w", err)
				}
				lastOutput = time.Now()
			}
		}
	}
}

func sameContent(a, b Snapshot) bool {
	a.StateChangedAt = time.Time{}
	b.StateChangedAt = time.Time{}
	return a == b
}
