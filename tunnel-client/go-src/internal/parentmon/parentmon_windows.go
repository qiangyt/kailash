package parentmon

import (
	"errors"
	"fmt"
	"syscall"
	"time"

	"golang.org/x/sys/windows"
)

type Monitor struct {
	ppid0        int
	childCreated time.Time
}

func newMonitor() (*Monitor, error) {
	created, err := processCreationTime(windows.CurrentProcess())
	if err != nil {
		return nil, fmt.Errorf("取本进程创建时间: %w", err)
	}
	return &Monitor{ppid0: syscall.Getppid(), childCreated: created}, nil
}

func (m *Monitor) Alive() bool {
	h, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, uint32(m.ppid0))
	if err != nil {
		return !errors.Is(err, windows.ERROR_INVALID_PARAMETER)
	}
	defer windows.CloseHandle(h)
	created, err := processCreationTime(h)
	if err != nil {

		return true
	}
	return parentPresent(true, created, m.childCreated)
}

func processCreationTime(h windows.Handle) (time.Time, error) {
	var creation, exit, kernel, user windows.Filetime
	if err := windows.GetProcessTimes(h, &creation, &exit, &kernel, &user); err != nil {
		return time.Time{}, err
	}
	return time.Unix(0, creation.Nanoseconds()), nil
}
