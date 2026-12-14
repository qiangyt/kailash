package install

import (

	_ "embed"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/i18n"
	"github.com/qiangyt/kailash/tunnel-client/internal/runstate"
	"github.com/qiangyt/kailash/tunnel-client/internal/svc"
)

var plistAsset string

var uiPlistAsset string

func InstallMacOSUser(l config.Layout, opt Options) error {
	if opt.Linger {
		return errors.New(i18n.Tr("--linger is a Linux user-level install option; macOS has no linger mechanism"))
	}

	if _, err := os.Stat(l.BinDir); err != nil {
		return i18n.Errorf("%s not found (%v) — drag Kailash Tunnel Client.app into ~/Applications first, then run install",
			filepath.Dir(l.BinDir), err)
	}

	uid := os.Getuid()

	wasLoaded, err := loadedViaPrint(runner, uid, svc.LaunchdLabel)
	if err != nil {
		return err
	}

	if wasLoaded {
		if err := svc.BootoutIgnoringMissing(runner, uid, svc.LaunchdLabel); err != nil {
			return i18n.Errorf("upgrade: failed to stop the old background program: %w", err)
		}
	}

	if err := os.MkdirAll(filepath.Dir(l.LogFile), 0o700); err != nil {
		return i18n.Errorf("failed to create log directory: %w", err)
	}

	if err := writeFileText(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdLabel),
		replacePlaceholders(plistAsset, map[string]string{"@HOME@": xmlEscape(l.Home)}), 0o644); err != nil {
		return i18n.Errorf("failed to write background program plist: %w", err)
	}
	if err := writeFileText(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdUILabel),
		replacePlaceholders(uiPlistAsset, map[string]string{"@HOME@": xmlEscape(l.Home)}), 0o644); err != nil {
		return i18n.Errorf("failed to write tray plist: %w", err)
	}

	if wasLoaded {
		if err := bootstrapPlist(runner, uid, svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdLabel)); err != nil {
			return i18n.Errorf("upgrade: failed to reload the background program: %w", err)
		}
	}

	return launchTray(l)
}

func UninstallMacOSUser(l config.Layout, opt Options) error {
	uid := os.Getuid()

	if err := svc.BootoutIgnoringMissing(runner, uid, svc.LaunchdLabel); err != nil {
		return i18n.Errorf("failed to remove background program: %w", err)
	}
	if err := svc.BootoutIgnoringMissing(runner, uid, svc.LaunchdUILabel); err != nil {
		return i18n.Errorf("failed to remove tray: %w", err)
	}

	if err := removeIfExists(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdLabel)); err != nil {
		return err
	}
	if err := removeIfExists(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdUILabel)); err != nil {
		return err
	}

	if err := enableService(runner, uid, svc.LaunchdLabel); err != nil {
		return i18n.Errorf("failed to clear the background program disable record: %w", err)
	}
	if err := enableService(runner, uid, svc.LaunchdUILabel); err != nil {
		return i18n.Errorf("failed to clear the tray disable record: %w", err)
	}

	if err := runstate.Remove(l.StateDir); err != nil {
		return i18n.Errorf("failed to remove state files: %w", err)
	}

	if opt.Purge {
		if err := os.RemoveAll(l.StateDir); err != nil {
			return i18n.Errorf("failed to remove state directory (including config): %w", err)
		}
		if err := os.RemoveAll(filepath.Dir(l.LogFile)); err != nil {
			return i18n.Errorf("failed to remove log directory: %w", err)
		}
	}
	return nil
}

func enableService(run Runner, uid int, label string) error {
	code, out, err := run(svc.CallTimeout, "launchctl", "enable", svc.LaunchdServiceTarget(uid, label))
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("launchctl enable exit code %d: %s", code, strings.TrimSpace(out))
	}
	return nil
}

func loadedViaPrint(run Runner, uid int, label string) (bool, error) {
	code, _, err := run(svc.CallTimeout, "launchctl", "print", svc.LaunchdServiceTarget(uid, label))
	if err != nil {
		return false, err
	}
	return code == 0, nil
}

func bootstrapPlist(run Runner, uid int, plistPath string) error {
	code, out, err := run(svc.CallTimeout, "launchctl", "bootstrap", fmt.Sprintf("gui/%d", uid), plistPath)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("launchctl bootstrap exit code %d: %s", code, strings.TrimSpace(out))
	}
	return nil
}

func launchTray(l config.Layout) error {
	uiPath := filepath.Join(l.BinDir, uiBinName)
	cmd := exec.Command(uiPath)
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := cmd.Start(); err != nil {
		return i18n.Errorf("failed to launch tray: %w", err)
	}
	return nil
}
