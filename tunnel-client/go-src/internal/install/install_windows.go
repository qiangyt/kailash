package install

import (

	_ "embed"
	"errors"
	"io/fs"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strings"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/i18n"
	"github.com/qiangyt/kailash/tunnel-client/internal/runstate"
	"github.com/qiangyt/kailash/tunnel-client/internal/svc"
)

var taskAsset string

const trayImageName = uiBinName + ".exe"

const (
	runKeyPath    = `Software\Microsoft\Windows\CurrentVersion\Run`
	envKeyPath    = `Environment`
	pathValueName = `Path`
)

func uiBinPath(l config.Layout) string {
	return filepath.Join(l.BinDir, trayImageName)
}

type regStore interface {

	getString(keyPath, valueName string) (data string, expand bool, exists bool, err error)

	setString(keyPath, valueName, data string, expand bool) error

	deleteValue(keyPath, valueName string) error
}

type windowsRegStore struct{}

func (windowsRegStore) getString(keyPath, valueName string) (string, bool, bool, error) {
	k, err := registry.OpenKey(registry.CURRENT_USER, keyPath, registry.QUERY_VALUE)
	if err != nil {
		if errors.Is(err, registry.ErrNotExist) {
			return "", false, false, nil
		}
		return "", false, false, i18n.Errorf("failed to open registry key HKCU\\%s: %w", keyPath, err)
	}

	defer k.Close()
	data, typ, err := k.GetStringValue(valueName)
	if err != nil {
		if errors.Is(err, registry.ErrNotExist) {
			return "", false, false, nil
		}

		return "", false, false, i18n.Errorf("failed to read registry value HKCU\\%s\\%s: %w", keyPath, valueName, err)
	}
	return data, typ == registry.EXPAND_SZ, true, nil
}

func (windowsRegStore) setString(keyPath, valueName, data string, expand bool) error {

	k, _, err := registry.CreateKey(registry.CURRENT_USER, keyPath, registry.SET_VALUE)
	if err != nil {
		return i18n.Errorf("failed to open/create registry key HKCU\\%s: %w", keyPath, err)
	}
	defer k.Close()
	if expand {
		err = k.SetExpandStringValue(valueName, data)
	} else {
		err = k.SetStringValue(valueName, data)
	}
	if err != nil {
		return i18n.Errorf("failed to write registry value HKCU\\%s\\%s: %w", keyPath, valueName, err)
	}
	return nil
}

func (windowsRegStore) deleteValue(keyPath, valueName string) error {
	k, err := registry.OpenKey(registry.CURRENT_USER, keyPath, registry.SET_VALUE)
	if err != nil {
		if errors.Is(err, registry.ErrNotExist) {
			return nil
		}
		return i18n.Errorf("failed to open registry key HKCU\\%s: %w", keyPath, err)
	}
	defer k.Close()
	if err := k.DeleteValue(valueName); err != nil && !errors.Is(err, registry.ErrNotExist) {
		return i18n.Errorf("failed to delete registry value HKCU\\%s\\%s: %w", keyPath, valueName, err)
	}
	return nil
}

var regStoreImpl regStore = windowsRegStore{}

var processAlive = svc.ProcessAlive

var processState = svc.ProcessAliveState

var launchTray = func(l config.Layout) error {
	if err := exec.Command(uiBinPath(l)).Start(); err != nil {
		return i18n.Errorf("failed to launch tray: %w", err)
	}
	return nil
}

func InstallWindowsUser(l config.Layout, opt Options) error {

	if opt.Linger {
		return errors.New(i18n.Tr("--linger is a Linux user-level install option; Windows has no linger mechanism"))
	}

	sid, err := svc.CurrentUserSID()
	if err != nil {
		return err
	}
	taskName, err := svc.ScheduledTaskName()
	if err != nil {
		return err
	}

	if err := killTray(); err != nil {
		return err
	}

	exists, wasEnabled, wasRunning, err := recordTaskState(l, taskName)
	if err != nil {
		return err
	}
	if exists {
		if err := schtasksOK("/change", "/tn", taskName, "/disable"); err != nil {
			return i18n.Errorf("upgrade: failed to disable the old task: %w", err)
		}
	}

	if err := importTaskXML(l, taskName, sid); err != nil {
		return err
	}

	if exists && !wasEnabled {
		if err := schtasksOK("/change", "/tn", taskName, "/disable"); err != nil {
			return i18n.Errorf("upgrade: failed to restore the user's disabled state: %w", err)
		}
	}

	if err := regStoreImpl.setString(runKeyPath, uiBinName, uiBinPath(l), false); err != nil {
		return err
	}

	if err := ensurePathEntry(l.BinDir); err != nil {
		return err
	}

	if err := restrictStateDirACL(l.StateDir, sid); err != nil {
		return err
	}

	if wasEnabled {
		if err := schtasksOK("/change", "/tn", taskName, "/enable"); err != nil {
			return i18n.Errorf("upgrade: failed to restore the enabled state: %w", err)
		}
	}
	if wasRunning {
		if err := schtasksOK("/run", "/tn", taskName); err != nil {
			return i18n.Errorf("upgrade: failed to restart the background program: %w", err)
		}
	}

	return launchTray(l)
}

func UninstallWindowsUser(l config.Layout, opt Options) error {
	taskName, err := svc.ScheduledTaskName()
	if err != nil {
		return err
	}

	if err := killTray(); err != nil {
		return err
	}

	if err := schtasksIgnoringMissing("/change", taskName, "/tn", taskName, "/disable"); err != nil {
		return err
	}

	if pid, pidErr := runstate.ReadPID(l.StateDir); pidErr == nil && processAlive(pid, l.CLIPath(), l.BackgroundPath()) {

		if err := svc.KillTree(runner, pid, []string{l.CLIPath(), l.BackgroundPath()}, processState); err != nil {
			return err
		}
	}

	if err := schtasksIgnoringMissing("/delete", taskName, "/tn", taskName, "/f"); err != nil {
		return err
	}

	if err := regStoreImpl.deleteValue(runKeyPath, uiBinName); err != nil {
		return err
	}

	if err := removePathEntry(l.BinDir); err != nil {
		return err
	}

	if err := runstate.Remove(l.StateDir); err != nil {
		return i18n.Errorf("failed to remove state files: %w", err)
	}

	if opt.Purge {
		if err := purgeStateDirKeepLock(l.StateDir); err != nil {
			return err
		}
	}
	return nil
}

func PrepareUpgradeWindowsUser(l config.Layout) error {
	taskName, err := svc.ScheduledTaskName()
	if err != nil {
		return err
	}

	if err := killTray(); err != nil {
		return err
	}

	exists, wasEnabled, _, err := recordTaskState(l, taskName)
	if err != nil {
		return err
	}
	if !exists {

		return nil
	}

	if err := schtasksOK("/change", "/tn", taskName, "/disable"); err != nil {
		return i18n.Errorf("prepare-upgrade: failed to disable the scheduled task: %w", err)
	}

	if pid, pidErr := runstate.ReadPID(l.StateDir); pidErr == nil && processAlive(pid, l.CLIPath(), l.BackgroundPath()) {
		if err := svc.KillTree(runner, pid, []string{l.CLIPath(), l.BackgroundPath()}, processState); err != nil {
			return i18n.Errorf("prepare-upgrade: failed to terminate the background process: %w", err)
		}
	}

	if wasEnabled {
		if err := schtasksOK("/change", "/tn", taskName, "/enable"); err != nil {
			return i18n.Errorf("prepare-upgrade: failed to restore the scheduled task enabled state: %w", err)
		}
	}
	return nil
}

const controlLockFileName = "control.lock"

func purgeStateDirKeepLock(stateDir string) error {
	if _, err := os.Stat(stateDir); os.IsNotExist(err) {
		return nil
	}

	var dirs []string
	err := filepath.WalkDir(stateDir, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if d.IsDir() {
			if path != stateDir {
				dirs = append(dirs, path)
			}
			return nil
		}
		if d.Name() == controlLockFileName {
			return nil
		}
		return os.Remove(path)
	})
	if err != nil {
		return i18n.Errorf("failed to empty state directory %s (control.lock and the directory itself are cleaned up by the CLI after it releases the lock): %w", stateDir, err)
	}
	sort.Slice(dirs, func(i, j int) bool { return len(dirs[i]) > len(dirs[j]) })
	for _, dir := range dirs {
		if err := os.Remove(dir); err != nil {
			return i18n.Errorf("failed to remove subdirectory %s under the state directory: %w", dir, err)
		}
	}
	return nil
}

func recordTaskState(l config.Layout, taskName string) (exists, wasEnabled, wasRunning bool, err error) {
	exists, xmlText, err := svc.ScheduledTaskXML(runner, taskName)
	if err != nil {
		return false, false, false, err
	}
	if !exists {
		return false, false, false, nil
	}
	wasEnabled = taskEnabledFromXML(xmlText)
	if _, pidErr := runstate.ReadPID(l.StateDir); pidErr != nil {

		return true, wasEnabled, false, nil
	}

	return true, wasEnabled, wasEnabled, nil
}

func taskEnabledFromXML(xmlText string) bool {
	return !strings.Contains(xmlText, "<Enabled>false</Enabled>")
}

func importTaskXML(l config.Layout, taskName, sid string) error {
	if err := os.MkdirAll(l.StateDir, 0o700); err != nil {
		return i18n.Errorf("failed to create state directory: %w", err)
	}
	content := replacePlaceholders(taskAsset, map[string]string{
		"@SID@":      sid,
		"@CLI_PATH@": xmlEscape(l.BackgroundPath()),
	})
	tmp, err := os.CreateTemp(l.StateDir, "task-*.xml")
	if err != nil {
		return err
	}
	xmlPath := tmp.Name()
	if _, err := tmp.WriteString(content); err != nil {
		tmp.Close()
		os.Remove(xmlPath)
		return err
	}
	if err := tmp.Close(); err != nil {
		os.Remove(xmlPath)
		return err
	}

	if err := schtasksOK("/create", "/tn", taskName, "/xml", xmlPath, "/f"); err != nil {

		if rmErr := os.Remove(xmlPath); rmErr != nil {
			return i18n.Errorf("failed to import the scheduled task (%v); deleting the temporary task.xml %s failed as well (%v), remove it manually", err, xmlPath, rmErr)
		}
		return i18n.Errorf("failed to import the scheduled task: %w", err)
	}
	if err := os.Remove(xmlPath); err != nil {
		return i18n.Errorf("failed to delete the temporary task.xml %s (a file containing the SID and local paths must not stay on disk): %w", xmlPath, err)
	}
	return nil
}

var xmlEscape = strings.NewReplacer("&", "&amp;", "<", "&lt;", ">", "&gt;").Replace

const taskkillNotFoundExitCode = 128

func killTray() error {
	code, out, err := runner(svc.CallTimeout, "taskkill", "/F", "/IM", trayImageName)
	if err != nil {
		return err
	}
	if code == 0 || code == taskkillNotFoundExitCode {
		return nil
	}
	return i18n.Errorf("failed to terminate the tray (exit code %d): %s", code, strings.TrimSpace(out))
}

func restrictStateDirACL(stateDir, sid string) error {
	code, out, err := runner(svc.CallTimeout, "icacls", stateDir, "/inheritance:r", "/grant:r",
		"*"+sid+":(OI)(CI)F", "*S-1-5-18:(OI)(CI)F", "*S-1-5-32-544:(OI)(CI)F")
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("failed to set the state directory ACL (exit code %d): %s", code, strings.TrimSpace(out))
	}
	return nil
}

var broadcastSettingChange = func() {
	user32 := windows.NewLazySystemDLL("user32.dll")
	sendMessageTimeout := user32.NewProc("SendMessageTimeoutW")
	if err := sendMessageTimeout.Find(); err != nil {
		return
	}
	envPtr, err := windows.UTF16PtrFromString("Environment")
	if err != nil {
		return
	}
	const (
		hwndBroadcast    = 0xFFFF
		wmSettingChange  = 0x001A
		smtoAbortIfHung  = 0x0002
		broadcastTimeout = 1000
	)

	_, _, _ = sendMessageTimeout.Call(
		hwndBroadcast, wmSettingChange, 0,
		uintptr(unsafe.Pointer(envPtr)),
		smtoAbortIfHung, broadcastTimeout)
}

func ensurePathEntry(binDir string) error {
	data, expand, exists, err := regStoreImpl.getString(envKeyPath, pathValueName)
	if err != nil {
		return err
	}
	if exists && pathContainsDir(data, binDir) {
		return nil
	}

	if err := regStoreImpl.setString(envKeyPath, pathValueName, appendPathEntry(data, binDir), expand || !exists); err != nil {
		return err
	}
	broadcastSettingChange()
	return nil
}

func removePathEntry(binDir string) error {
	data, expand, exists, err := regStoreImpl.getString(envKeyPath, pathValueName)
	if err != nil {
		return err
	}
	if !exists {
		return nil
	}
	var kept []string
	changed := false
	for _, e := range strings.Split(data, ";") {
		if strings.EqualFold(e, binDir) {
			changed = true
			continue
		}
		kept = append(kept, e)
	}
	if !changed {
		return nil
	}

	if err := regStoreImpl.setString(envKeyPath, pathValueName, strings.Join(kept, ";"), expand); err != nil {
		return err
	}

	broadcastSettingChange()
	return nil
}

func pathContainsDir(pathText, dir string) bool {
	for _, e := range strings.Split(pathText, ";") {
		if strings.EqualFold(e, dir) {
			return true
		}
	}
	return false
}

func appendPathEntry(pathText, dir string) string {
	if strings.TrimSpace(pathText) == "" {
		return dir
	}
	return pathText + ";" + dir
}

func schtasksOK(sub string, args ...string) error {
	code, out, err := runner(svc.CallTimeout, "schtasks", append([]string{sub}, args...)...)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("schtasks %s exit code %d: %s", sub, code, strings.TrimSpace(out))
	}
	return nil
}

func schtasksIgnoringMissing(sub, taskName string, args ...string) error {
	code, out, err := runner(svc.CallTimeout, "schtasks", append([]string{sub}, args...)...)
	if err != nil {
		return err
	}
	if code == 0 {
		return nil
	}
	exists, _, probeErr := svc.ScheduledTaskXML(runner, taskName)
	if probeErr != nil {
		return i18n.Errorf("schtasks %s exit code %d: %s; probing whether the task exists failed as well: %v",
			sub, code, strings.TrimSpace(out), probeErr)
	}
	if !exists {
		return nil
	}
	return i18n.Errorf("schtasks %s exit code %d: %s", sub, code, strings.TrimSpace(out))
}
