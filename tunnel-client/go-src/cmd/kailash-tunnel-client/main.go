package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	checkpkg "github.com/qiangyt/kailash/tunnel-client/internal/check"
	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/install"
	"github.com/qiangyt/kailash/tunnel-client/internal/logio"
	"github.com/qiangyt/kailash/tunnel-client/internal/parentmon"
	"github.com/qiangyt/kailash/tunnel-client/internal/procattr"
	runpkg "github.com/qiangyt/kailash/tunnel-client/internal/run"
	"github.com/qiangyt/kailash/tunnel-client/internal/status"
	"github.com/qiangyt/kailash/tunnel-client/internal/svc"
)

var version = "0.0.0-dev"

var availableCommands = []string{
	"version", "status", "run", "check",
	"configure", "start", "stop", "restart", "logs", "install", "uninstall",
	"prepare-upgrade",
}

func run(args []string) (string, error) {
	command := ""
	rest := []string(nil)
	if len(args) > 0 {
		command = args[0]
		rest = args[1:]
	}

	switch command {
	case "version":
		if len(rest) > 0 {

			return "", fmt.Errorf("version 不接受参数（得到了 %q）", rest[0])
		}
		return version + "\n", nil
	case "status":
		return runStatus(rest)
	case "run":
		return runRun(rest)
	case "check":
		return runCheck(rest)
	case "configure":
		return runConfigure(rest)
	case "start":
		return runControl("start", rest, startFn)
	case "stop":
		return runControl("stop", rest, stopFn)
	case "restart":
		return runControl("restart", rest, restartFn)
	case "logs":
		return runLogs(rest)
	case "install":
		return runInstall(rest)
	case "uninstall":
		return runUninstall(rest)
	case "prepare-upgrade":
		return runPrepareUpgrade(rest)
	case "":
		return "", unknownCommandError("")
	default:
		return "", unknownCommandError(command)
	}
}

func runStatus(args []string) (string, error) {
	configDir, stateDir, chiselPath, watch, err := parseDirFlags(args,
		map[string]bool{"--json": true, "--watch": true},
		"available flags are [--json] [--watch] [--config-dir <目录>] [--state-dir <目录>] [--chisel-path <路径>]")
	if err != nil {
		return "", err
	}

	layout, err := config.Detect()
	if err != nil {
		return "", err
	}
	applyDirOverrides(&layout, configDir, stateDir, chiselPath)
	chiselVer := chiselVersion(layout.ChiselPath)

	alive := func(pid int) svc.ProcessState {
		return svc.ProcessAliveState(pid, layout.CLIPath(), layout.BackgroundPath(), layout.ChiselPath)
	}

	if !watch {
		snap, err := status.Build(layout, alive, version, chiselVer)
		if err != nil {
			return "", err
		}
		return string(snap.JSON()), nil
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	err = status.Watch(ctx, layout, alive, status.WatchOptions{
		Interval:      time.Second,
		Heartbeat:     30 * time.Second,
		Out:           os.Stdout,
		Err:           os.Stderr,
		ClientVersion: version,
		ChiselVersion: chiselVer,
		ParentAlive:   watchParentMonitor(os.Stderr),
	})
	if errors.Is(err, context.Canceled) {
		return "", nil
	}
	return "", err
}

func watchParentMonitor(diag io.Writer) func() bool {
	if !parentmon.Requested() {
		return nil
	}
	monitor, err := parentmon.New()
	if err != nil {
		fmt.Fprintf(diag, "[status-watch] 父死监控启用失败，按无监控继续: %v\n", err)
		return nil
	}
	return monitor.Alive
}

func runRun(args []string) (string, error) {
	configDir, stateDir, chiselPath, _, err := parseDirFlags(args, nil,
		"available flags are [--config-dir <目录>] [--state-dir <目录>] [--chisel-path <路径>]")
	if err != nil {
		return "", err
	}

	layout, err := config.Detect()
	if err != nil {
		return "", err
	}
	applyDirOverrides(&layout, configDir, stateDir, chiselPath)
	if err := redirectRunOutput(layout); err != nil {
		return "", err
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	prepared, err := runpkg.Prepare(ctx, layout, os.Getpid())
	if err != nil {
		if errors.Is(err, context.Canceled) {

			return "", nil
		}
		return "", err
	}
	usePreparedRunOutput(prepared.LogFile)
	if err := runpkg.Launch(prepared); err != nil {
		return "", err
	}
	return "", nil
}

func runCheck(args []string) (string, error) {
	if len(args) != 1 || args[0] != "--stdin" {
		return "", fmt.Errorf("check 只接受唯一参数 --stdin（用法：check --stdin）")
	}

	input, err := io.ReadAll(os.Stdin)
	if err != nil {
		return "", fmt.Errorf("读标准输入: %w", err)
	}

	ctx, stop := signal.NotifyContext(context.Background(), checkSignals()...)
	defer stop()
	result, err := checkpkg.Run(ctx, input)
	if err != nil {
		if errors.Is(err, context.Canceled) {

			os.Exit(130)
		}
		return "", err
	}
	out, err := json.Marshal(result)
	if err != nil {
		return "", err
	}
	fmt.Println(string(out))
	os.Exit(result.ExitCode())
	return "", nil
}

var (
	detectFn = config.Detect

	configureFn = func(l config.Layout, newConfig []byte) svc.ConfigureResult {
		m, err := svc.New(l)
		if err != nil {
			return svc.ConfigureResult{FailStep: "control", Err: fmt.Errorf("获取服务管理器: %w", err)}
		}
		return svc.Configure(l, m, newConfig)
	}

	startFn   = func(l config.Layout) error { return controlWithManager(l, svc.Start) }
	stopFn    = func(l config.Layout) error { return controlWithManager(l, svc.Stop) }
	restartFn = func(l config.Layout) error { return controlWithManager(l, svc.Restart) }

	installFn   = installUser
	uninstallFn = uninstallUser

	prepareUpgradeFn = prepareUpgradeUser

	precheckFn = preControlCheck
)

func controlWithManager(l config.Layout, op func(config.Layout, svc.Manager) error) error {
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("获取服务管理器: %w", err)
	}
	return op(l, m)
}

func runConfigure(args []string) (string, error) {
	if len(args) != 1 || args[0] != "--stdin" {
		return "", fmt.Errorf("configure 只接受唯一参数 --stdin（用法：configure --stdin）")
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	input, err := io.ReadAll(os.Stdin)
	if err != nil {
		return "", fmt.Errorf("读标准输入: %w", err)
	}
	out, exitCode, err := configureRun(layout, input)
	if err != nil {
		return "", err
	}

	fmt.Print(out)
	if exitCode != 0 {
		os.Exit(exitCode)
	}
	return "", nil
}

func configureRun(l config.Layout, input []byte) (string, int, error) {
	draft, ok := checkpkg.StdinJSON(input)
	if !ok {
		res := svc.ConfigureResult{FailStep: "validate", Err: errors.New("输入 JSON 不合法")}
		return configureResultJSON(res)
	}
	if err := checkpkg.ValidateDraft(draft); err != nil {
		return configureResultJSON(svc.ConfigureResult{FailStep: "validate", Err: err})
	}
	return configureResultJSON(configureFn(l, config.Render(draft)))
}

func configureResultJSON(res svc.ConfigureResult) (string, int, error) {
	out := struct {
		ConfigSaved bool   `json:"configSaved"`
		Restarted   bool   `json:"restarted"`
		FailStep    string `json:"failStep"`
		Error       string `json:"error"`
	}{
		ConfigSaved: res.ConfigSaved,
		Restarted:   res.Restarted,
		FailStep:    res.FailStep,
	}
	if res.Err != nil {
		out.Error = res.Err.Error()
	}
	b, err := json.Marshal(out)
	if err != nil {
		return "", 0, err
	}
	return string(b) + "\n", res.ExitCode(), nil
}

func runControl(name string, args []string, op func(config.Layout) error) (string, error) {
	if len(args) > 0 {
		return "", fmt.Errorf("%s 不接受参数（得到了 %q）", name, args[0])
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	return "", op(layout)
}

func runLogs(args []string) (string, error) {
	if len(args) > 0 {
		return "", fmt.Errorf("logs 不接受参数（得到了 %q）", args[0])
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	data, err := logio.ReadFile(layout.LogFile)
	if err != nil {
		if os.IsNotExist(err) {
			return "", fmt.Errorf("还没有日志：%s 不存在——后台程序还没跑过（先 configure 保存配置，装好后由服务管理器拉起）", layout.LogFile)
		}
		return "", fmt.Errorf("读日志文件 %s: %w", layout.LogFile, err)
	}
	return tailLines(string(data), logTailLines), nil
}

const logTailLines = 200

func tailLines(text string, n int) string {
	lines := strings.Split(text, "\n")
	if len(lines) > 0 && lines[len(lines)-1] == "" {
		lines = lines[:len(lines)-1]
	}
	if len(lines) > n {
		lines = lines[len(lines)-n:]
	}
	if len(lines) == 0 {
		return ""
	}
	return strings.Join(lines, "\n") + "\n"
}

func runInstall(args []string) (string, error) {
	opt, err := parseInstallFlags(args)
	if err != nil {
		return "", err
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	if err := precheckFn(layout); err != nil {
		return "", err
	}
	if err := preInstallCheck(layout); err != nil {
		return "", err
	}
	release, err := svc.Acquire(layout.LockFile, svc.ControlLockWait)
	if err != nil {
		return "", err
	}
	defer release()
	return "", installFn(layout, opt)
}

func runUninstall(args []string) (string, error) {
	opt, err := parseUninstallFlags(args)
	if err != nil {
		return "", err
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	if err := precheckFn(layout); err != nil {
		return "", err
	}
	release, err := svc.Acquire(layout.LockFile, svc.ControlLockWait)
	if err != nil {
		return "", err
	}
	uerr := uninstallFn(layout, opt)
	release()
	if uerr == nil && opt.Purge {

		_ = os.Remove(layout.LockFile)
		_ = os.Remove(filepath.Dir(layout.LockFile))
	}
	return "", uerr
}

func runPrepareUpgrade(args []string) (string, error) {
	if len(args) > 0 {
		return "", fmt.Errorf("prepare-upgrade 不接受参数（得到了 %q）", args[0])
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	release, err := svc.Acquire(layout.LockFile, svc.ControlLockWait)
	if err != nil {
		return "", err
	}
	defer release()
	return "", prepareUpgradeFn(layout)
}

func parseInstallFlags(args []string) (install.Options, error) {
	usage := "available flags are [--user] [--linger]"
	var opt install.Options
	for _, arg := range args {
		switch arg {
		case "--user":

		case "--linger":
			opt.Linger = true
		case "--system":
			return install.Options{}, errors.New("--system 不受支持：系统级安装由 .deb 安装包承担，命令行的 install 只提供用户级安装")
		default:
			return install.Options{}, fmt.Errorf("unknown flag %q: %s", arg, usage)
		}
	}
	return opt, nil
}

func parseUninstallFlags(args []string) (install.Options, error) {
	usage := "available flags are [--purge]"
	var opt install.Options
	for _, arg := range args {
		switch arg {
		case "--purge":
			opt.Purge = true
		default:
			return install.Options{}, fmt.Errorf("unknown flag %q: %s", arg, usage)
		}
	}
	return opt, nil
}

func parseDirFlags(args []string, boolFlags map[string]bool, usage string) (configDir, stateDir, chiselPath string, watch bool, err error) {
	watch = false
	i := 0
	for i < len(args) {
		arg := args[i]
		switch arg {
		case "--config-dir":
			if i+1 >= len(args) {
				return "", "", "", false, fmt.Errorf("--config-dir 需要跟一个目录参数")
			}
			i++
			configDir = args[i]
		case "--state-dir":
			if i+1 >= len(args) {
				return "", "", "", false, fmt.Errorf("--state-dir 需要跟一个目录参数")
			}
			i++
			stateDir = args[i]
		case "--chisel-path":
			if i+1 >= len(args) {
				return "", "", "", false, fmt.Errorf("--chisel-path 需要跟一个路径参数")
			}
			i++
			chiselPath = args[i]
		default:
			if !boolFlags[arg] {
				return "", "", "", false, fmt.Errorf("unknown flag %q: %s", arg, usage)
			}
			if arg == "--watch" {
				watch = true
			}
		}
		i++
	}
	return configDir, stateDir, chiselPath, watch, nil
}

func applyDirOverrides(layout *config.Layout, configDir, stateDir, chiselPath string) {
	if configDir != "" {
		layout.ConfigFile = filepath.Join(configDir, config.FileName)
	}
	if stateDir != "" {
		layout.StateDir = stateDir
		layout.LogFile = filepath.Join(stateDir, "client.log")
		if !layout.System {
			layout.LockFile = filepath.Join(stateDir, "control.lock")
		}
	}
	if chiselPath != "" {
		layout.ChiselPath = chiselPath
	}
}

func chiselVersion(path string) string {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, path, "--version")
	cmd.SysProcAttr = procattr.ProcessAttr()
	out, err := cmd.Output()
	if err != nil {
		return ""
	}
	fields := strings.Fields(string(out))
	if len(fields) == 0 {
		return ""
	}
	return fields[0]
}

func unknownCommandError(command string) error {
	if command == "" {
		return fmt.Errorf("unknown command: expected one of [%s], got no command",
			strings.Join(availableCommands, ", "))
	}
	return fmt.Errorf("unknown command %q: available commands are [%s]",
		command, strings.Join(availableCommands, ", "))
}

func main() {
	output, err := run(os.Args[1:])
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	fmt.Print(output)
}
