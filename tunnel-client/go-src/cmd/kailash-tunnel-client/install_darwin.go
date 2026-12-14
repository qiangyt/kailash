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
		return errors.New("--linger 只能与 Linux 用户级安装一起用（macOS 没有 linger 机制）")
	}
	return install.InstallMacOSUser(l, opt)
}

func uninstallUser(l config.Layout, opt install.Options) error {
	return install.UninstallMacOSUser(l, opt)
}

func prepareUpgradeUser(config.Layout) error {
	return errors.New("prepare-upgrade 只给 Windows 的 MSI 升级脚本用（设计 §4），macOS 没有 MSI 安装包，升级把新的 Kailash Tunnel Client.app 拖进 ~/Applications 后运行 install --user")
}
