package svc

import (
	"github.com/qiangyt/kailash/tunnel-client/internal/config"
)

type systemdUserManager struct {
	systemdCore
}

func newSystemdUser(l config.Layout) *systemdUserManager {
	return &systemdUserManager{systemdCore{run: RunCommand, scope: []string{"--user"}}}
}

func (m *systemdUserManager) CanControl() (bool, error) {
	return true, nil
}

var _ Manager = (*systemdUserManager)(nil)
