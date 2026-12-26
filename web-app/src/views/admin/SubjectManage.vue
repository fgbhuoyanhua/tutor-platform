<template>
  <div>
    <el-card>
      <div class="page-head">
        <div>
          <h3 class="page-title">科目管理</h3>
          <p class="page-desc">
            维护家教科目分类，支持顶级科目与子分类。已被家教信息引用或含子分类的科目不可直接删除；前台公开科目仍只展示顶级分类。
          </p>
        </div>
        <div class="head-actions">
          <el-button :loading="loading" @click="loadSubjects">刷新</el-button>
          <el-button type="primary" @click="openAdd">新增科目</el-button>
        </div>
      </div>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="name" label="科目名称" min-width="180" />
        <el-table-column label="上级分类" min-width="160">
          <template #default="{ row }">
            <el-tag v-if="!row.parentId" size="small" type="info" effect="plain">顶级</el-tag>
            <span v-else>{{ parentName(row.parentId) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sort" label="排序值" width="110" />
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" :disabled="deletingId === row.id" @click="remove(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无科目数据" />
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="editing ? '编辑科目' : '新增科目'"
      width="480px"
      :close-on-click-modal="false"
      @closed="resetForm"
    >
      <el-form label-width="90px" @submit.prevent>
        <el-form-item label="科目名称" required>
          <el-input
            v-model="form.name"
            maxlength="50"
            show-word-limit
            clearable
            placeholder="请输入科目名称（1-50字）"
          />
        </el-form-item>
        <el-form-item v-if="!editing" label="上级分类">
          <el-select v-model="form.parentId" style="width: 100%">
            <el-option :value="0" label="顶级科目（无上级）" />
            <el-option
              v-for="s in list"
              :key="s.id"
              :value="s.id"
              :label="s.parentId ? `　└ ${s.name}` : s.name"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="排序值">
          <el-input-number v-model="form.sort" :min="0" :max="999999" :precision="0" style="width: 180px" />
          <span class="form-tip">数值越小越靠前</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="submitting" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">
          {{ editing ? '保存修改' : '确定新增' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  adminSubjects,
  addSubject,
  updateSubject,
  deleteSubject,
  type SubjectEntity,
} from '@tutor-platform/frontend-common';

const loading = ref(false);
const submitting = ref(false);
const deletingId = ref<number | null>(null);
const list = ref<SubjectEntity[]>([]);
const dialogVisible = ref(false);
const editing = ref<SubjectEntity | null>(null);
const form = reactive({ name: '', parentId: 0, sort: 0 });

const parentMap = computed(() => {
  const map = new Map<number, string>();
  for (const s of list.value) map.set(s.id, s.name);
  return map;
});

function parentName(parentId: number): string {
  return parentMap.value.get(parentId) ?? `分类 #${parentId}`;
}

onMounted(() => loadSubjects());

async function loadSubjects() {
  loading.value = true;
  try {
    const data = await adminSubjects();
    list.value = Array.isArray(data) ? data : [];
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加载科目失败');
  } finally {
    loading.value = false;
  }
}

function openAdd() {
  editing.value = null;
  form.name = '';
  form.parentId = 0;
  form.sort = 0;
  dialogVisible.value = true;
}

function openEdit(row: SubjectEntity) {
  editing.value = row;
  form.name = row.name ?? '';
  form.parentId = row.parentId ?? 0;
  form.sort = row.sort ?? 0;
  dialogVisible.value = true;
}

function resetForm() {
  editing.value = null;
  form.name = '';
  form.parentId = 0;
  form.sort = 0;
}

async function submitForm() {
  if (submitting.value) return;
  const name = form.name.trim();
  if (!name) {
    ElMessage.warning('科目名称不能为空');
    return;
  }
  if (name.length > 50) {
    ElMessage.warning('科目名称长度不能超过 50 字');
    return;
  }
  const sort = Number(form.sort);
  if (!Number.isInteger(sort) || sort < 0) {
    ElMessage.warning('排序值需为非负整数');
    return;
  }
  submitting.value = true;
  try {
    if (editing.value) {
      await updateSubject(editing.value.id, { name, sort });
      ElMessage.success('修改科目成功');
    } else {
      await addSubject(name, form.parentId ?? 0, sort);
      ElMessage.success('新增科目成功');
    }
    dialogVisible.value = false;
    await loadSubjects();
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '保存科目失败');
  } finally {
    submitting.value = false;
  }
}

async function remove(row: SubjectEntity) {
  if (deletingId.value !== null) return;
  try {
    await ElMessageBox.confirm(
      `确定删除科目「${row.name}」吗？已被家教信息引用或包含子分类的科目无法删除。`,
      '删除科目确认',
      { type: 'warning', confirmButtonText: '确定删除', cancelButtonText: '取消' }
    );
  } catch {
    return;
  }
  deletingId.value = row.id;
  try {
    await deleteSubject(row.id);
    ElMessage.success(`已删除科目「${row.name}」`);
    await loadSubjects();
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '删除科目失败');
  } finally {
    deletingId.value = null;
  }
}
</script>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
}

.page-title {
  margin: 0 0 6px;
  font-size: 18px;
  color: #1f2d3d;
}

.page-desc {
  margin: 0;
  font-size: 13px;
  color: #606266;
  line-height: 1.6;
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.form-tip {
  margin-left: 10px;
  font-size: 12px;
  color: #909399;
}
</style>
