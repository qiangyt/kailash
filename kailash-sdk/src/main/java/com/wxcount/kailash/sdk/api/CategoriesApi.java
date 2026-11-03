/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.CategoryDetail;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import java.util.List;

public interface CategoriesApi {

  List<CategoryInfo> listCategories();

  CategoryDetail getCategoryDetail(String category);

  void enable(String category);

  void disable(String category);
}
