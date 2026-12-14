package main

import (
	"errors"
	"fmt"
	"strings"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
	"github.com/qiangyt/kailash/tunnel-client/internal/install"
	"github.com/qiangyt/kailash/tunnel-client/internal/svc"
)

func preControlCheck(l config.Layout) error {
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("获取服务管理器: %w", err)
	}
	can, err := m.CanControl()
	if err != nil {
		return fmt.Errorf("无法确认当前用户的操作权限：%w", err)
	}
	if !can {
		return errors.New("当前用户没有权限做这个操作（系统级安装需要 root）")
	}
	return nil
}

func preInstallCheck(l config.Layout) error {
	if !l.System && strings.ContainsAny(l.Home, "\r\n") {
		return fmt.Errorf("Linux home 路径含回车或换行，无法写入 Desktop Entry：%q", l.Home)
	}
	return nil
}

func installUser(l config.Layout, opt install.Options) error {
	if l.System {
		return errors.New("系统级安装由 .deb 包管理，安装请用 dpkg -i / apt install 安装新版本；命令行的 install/uninstall 只针对用户级安装")
	}
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("获取服务管理器: %w", err)
	}
	return install.InstallLinuxUser(l, opt, m)
}

func uninstallUser(l config.Layout, opt install.Options) error {
	if l.System {
		return errors.New("系统级安装由 .deb 包管理，卸载请用 apt remove / dpkg -r；命令行的 install/uninstall 只针对用户级安装")
	}
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("获取服务管理器: %w", err)
	}
	return install.UninstallLinuxUser(l, opt, m)
}

func prepareUpgradeUser(config.Layout) error {
	return errors.New("prepare-upgrade 只给 Windows 的 MSI 升级脚本用（设计 §4），Linux 没有 MSI 安装包，升级直接覆盖程序文件后运行 install --user")
}
