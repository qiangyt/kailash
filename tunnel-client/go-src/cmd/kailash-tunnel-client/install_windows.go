package main

import (
	"errors"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/install"
)

func preControlCheck(l config.Layout) error { return nil }

func preInstallCheck(config.Layout) error { return nil }

func installUser(l config.Layout, opt install.Options) error {
	if opt.Linger {
		return errors.New("--linger 只能与 Linux 用户级安装一起用（Windows 没有 linger 机制）")
	}
	return install.InstallWindowsUser(l, opt)
}

func uninstallUser(l config.Layout, opt install.Options) error {
	return install.UninstallWindowsUser(l, opt)
}

func prepareUpgradeUser(l config.Layout) error {
	return install.PrepareUpgradeWindowsUser(l)
}
