//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package i18n

import (
	"os"
	"os/exec"
	"strings"
	"sync"
)

var (
	darwinLocaleOnce sync.Once
	darwinLocale     string
)

func platformLanguage() Language {
	for _, key := range []string{"LC_ALL", "LC_MESSAGES", "LANG"} {
		if v := os.Getenv(key); v != "" {
			return normalize(v)
		}
	}
	darwinLocaleOnce.Do(func() {
		out, err := exec.Command("defaults", "read", "-g", "AppleLocale").Output()
		if err == nil {
			darwinLocale = strings.TrimSpace(string(out))
		}
	})
	if darwinLocale == "" {
		return En
	}
	return normalize(darwinLocale)
}
