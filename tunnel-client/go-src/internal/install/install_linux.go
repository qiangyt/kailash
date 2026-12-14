package install

import (

	_ "embed"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/i18n"
	"github.com/qiangyt/kailash/tunnel-client/internal/runstate"
	"github.com/qiangyt/kailash/tunnel-client/internal/svc"
)

var unitAsset string

var desktopAsset string

var autostartAsset string

func desktopExecArg(path string) string {
	path = strings.ReplaceAll(path, "%", "%%")
	stringEscaped := strings.ReplaceAll(path, `\`, `\\`)
	execEscaped := strings.ReplaceAll(stringEscaped, `\`, `\\`)
	execEscaped = strings.NewReplacer(
		`"`, `\\"`,
		`$`, `\\$`,
		"`", "\\\\`",
	).Replace(execEscaped)
	return `"` + execEscaped + `"`
}

var sourceDir = func() (string, error) {
	self, err := os.Executable()
	if err != nil {
		return "", i18n.Errorf("failed to locate install source (own executable): %w", err)
	}
	return filepath.Dir(self), nil
}

func programFiles(l config.Layout, srcDir string) [][2]string {
	return [][2]string{
		{filepath.Join(srcDir, config.CLIBinName), filepath.Join(l.BinDir, config.CLIBinName)},
		{filepath.Join(srcDir, uiBinName), filepath.Join(filepath.Dir(l.ChiselPath), uiBinName)},
		{filepath.Join(srcDir, filepath.Base(l.ChiselPath)), l.ChiselPath},
	}
}

func checkSourceFiles(l config.Layout, srcDir string) error {
	for _, pair := range programFiles(l, srcDir) {
		if _, err := os.Stat(pair[0]); err != nil {
			return i18n.Errorf("missing program file %s in install source (%v) — incomplete package? the three files must sit in the same directory", pair[0], err)
		}
	}
	return nil
}

func InstallLinuxUser(l config.Layout, opt Options, m svc.Manager) error {

	if strings.ContainsAny(l.Home, "\r\n") {
		return i18n.Errorf("Linux home path contains a carriage return or line feed and cannot be written into a Desktop Entry: %q", l.Home)
	}

	if _, err := os.Stat(config.SystemUnitPath); err == nil {
		return i18n.Errorf("a system-level instance is already installed (unit file %s exists): system-level and user-level installs cannot coexist, uninstall one before installing the other",
			config.SystemUnitPath)
	}

	srcDir, err := sourceDir()
	if err != nil {
		return err
	}
	if err := checkSourceFiles(l, srcDir); err != nil {
		return err
	}

	wasRunning, wasEnabled, fresh, err := recordState(m)
	if err != nil {
		return err
	}

	if wasRunning {
		if err := systemctl("stop", svc.UnitName); err != nil {
			return i18n.Errorf("upgrade: failed to stop the old program: %w", err)
		}
	}

	for _, pair := range programFiles(l, srcDir) {
		if err := copyFileBinary(pair[0], pair[1]); err != nil {
			return err
		}
	}

	if err := os.MkdirAll(l.StateDir, 0o700); err != nil {
		return i18n.Errorf("failed to create state directory: %w", err)
	}

	unitPath := filepath.Join(l.Home, ".config", "systemd", "user", svc.UnitName)
	if err := writeFileText(unitPath, unitAsset, 0o644); err != nil {
		return i18n.Errorf("failed to write unit file: %w", err)
	}

	uiDesktopPath := filepath.Join(l.Home, ".local", "share", "kailash-tunnel-client", uiBinName)
	execReplacement := map[string]string{
		"@HOME@/.local/share/kailash-tunnel-client/" + uiBinName: "/bin/sh -c " + desktopExecArg(`exec "$0" "$@"`) + " " + desktopExecArg(uiDesktopPath),
	}
	if err := writeFileText(filepath.Join(l.Home, ".local", "share", "applications", "kailash-tunnel-client.desktop"),
		replacePlaceholders(desktopAsset, execReplacement), 0o644); err != nil {
		return i18n.Errorf("failed to write application menu entry: %w", err)
	}
	if err := writeFileText(filepath.Join(l.Home, ".config", "autostart", "kailash-tunnel-client-ui.desktop"),
		replacePlaceholders(autostartAsset, execReplacement), 0o644); err != nil {
		return i18n.Errorf("failed to write tray autostart entry: %w", err)
	}

	if err := systemctl("daemon-reload"); err != nil {
		return i18n.Errorf("daemon-reload failed: %w", err)
	}

	if fresh || wasEnabled {
		if err := systemctl("enable", svc.UnitName); err != nil {
			return i18n.Errorf("failed to enable unit: %w", err)
		}
	}

	if wasRunning {
		if err := systemctl("start", svc.UnitName); err != nil {
			return i18n.Errorf("upgrade: failed to restart: %w", err)
		}
	}

	if opt.Linger {
		if err := enableLinger(); err != nil {
			return err
		}
	}

	return launchTrayIfDesktop(l)
}

func UninstallLinuxUser(l config.Layout, opt Options, m svc.Manager) error {

	if err := m.Stop(); err != nil {
		return i18n.Errorf("failed to stop unit: %w", err)
	}

	if err := removeIfExists(filepath.Join(l.Home, ".config", "systemd", "user", svc.UnitName)); err != nil {
		return err
	}
	if err := systemctl("daemon-reload"); err != nil {
		return i18n.Errorf("daemon-reload failed: %w", err)
	}

	if err := removeIfExists(filepath.Join(l.Home, ".local", "share", "applications", "kailash-tunnel-client.desktop")); err != nil {
		return err
	}
	if err := removeIfExists(filepath.Join(l.Home, ".config", "autostart", "kailash-tunnel-client-ui.desktop")); err != nil {
		return err
	}

	shareDir := filepath.Dir(l.ChiselPath)
	if err := removeIfExists(filepath.Join(l.BinDir, config.CLIBinName)); err != nil {
		return err
	}
	if err := removeIfExists(filepath.Join(shareDir, uiBinName)); err != nil {
		return err
	}
	if err := removeIfExists(l.ChiselPath); err != nil {
		return err
	}
	if err := os.Remove(shareDir); err != nil && !os.IsNotExist(err) {

		return i18n.Errorf("failed to remove share directory %s (not empty?): %w", shareDir, err)
	}

	if err := runstate.Remove(l.StateDir); err != nil {
		return i18n.Errorf("failed to remove state files: %w", err)
	}

	if opt.Purge {
		if err := os.RemoveAll(l.StateDir); err != nil {
			return i18n.Errorf("failed to remove state directory (including logs): %w", err)
		}
		if err := os.RemoveAll(filepath.Dir(l.ConfigFile)); err != nil {
			return i18n.Errorf("failed to remove config directory: %w", err)
		}
	}
	return nil
}

func recordState(m svc.Manager) (wasRunning, wasEnabled, fresh bool, err error) {
	wasRunning, err = m.Running()
	switch {
	case err == nil:
	case errors.Is(err, svc.ErrUnitMissing):
		return false, false, true, nil
	default:
		return false, false, false, i18n.Errorf("cannot determine current unit state: %w", err)
	}
	wasEnabled, err = m.Enabled()
	if err != nil {
		return false, false, false, i18n.Errorf("cannot determine whether the unit is enabled: %w", err)
	}
	return wasRunning, wasEnabled, fresh, nil
}

func systemctl(sub string, args ...string) error {
	code, out, err := runner(svc.CallTimeout, "systemctl", append([]string{"--user", sub}, args...)...)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("systemctl --user %s failed (exit code %d): %s", sub, code, strings.TrimSpace(out))
	}
	return nil
}

func enableLinger() error {
	code, out, err := runner(svc.CallTimeout, "loginctl", "enable-linger")
	if err != nil {
		return i18n.Errorf("failed to enable linger: %w", err)
	}
	if code != 0 {
		return i18n.Errorf("failed to enable linger (exit code %d): %s", code, strings.TrimSpace(out))
	}
	code, out, err = runner(svc.CallTimeout, "loginctl", "show-user", strconv.Itoa(os.Getuid()), "--property=Linger")
	if err != nil {
		return i18n.Errorf("failed to verify linger result: %w", err)
	}
	if code != 0 || !strings.Contains(out, "Linger=yes") {
		return i18n.Errorf("linger was not enabled (show-user output %q) — some distributions require an administrator to allow user-level linger first",
			strings.TrimSpace(out))
	}
	return nil
}

func launchTrayIfDesktop(l config.Layout) error {
	if os.Getenv("DISPLAY") == "" && os.Getenv("WAYLAND_DISPLAY") == "" {
		return nil
	}
	uiPath := filepath.Join(filepath.Dir(l.ChiselPath), uiBinName)
	cmd := exec.Command(uiPath)
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := cmd.Start(); err != nil {
		return i18n.Errorf("failed to launch tray: %w", err)
	}
	return nil
}
