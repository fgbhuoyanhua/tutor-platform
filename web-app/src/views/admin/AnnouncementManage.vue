<template>
  <div>
    <el-card>
      <div class="toolbar">
        <el-radio-group v-model="statusFilter" size="small" @change="load(1)">
          <el-radio-button :label="''">全部</el-radio-button>
          <el-radio-button :label="1">已发布</el-radio-button>
          <el-radio-button :label="0">草稿</el-radio-button>
        </el-radio-group>
        <el-button type="primary" @click="openEdit(null)">新增公告</el-button>
      </div>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="标题" min-width="200">
          <template #default="{ row }">
            <el-tag v-if="row.pinned === 1" size="small" type="danger" effect="dark" style="margin-right:6px">置顶</el-tag>
            {{ row.title }}
          </template>
        </el-table-column>
        <el-table-column label="内容预览" min-width="260">
          <template #default="{ row }">
            <span class="preview">{{ row.content }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '已发布' : '草稿' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status !== 1"
              link
              type="success"
              size="small"
              @click="changeStatus(row, 1)"
            >
              发布
            </el-button>
            <el-button v-else link type="warning" size="small" @click="changeStatus(row, 0)">下线</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="暂无公告" />
      <el-pagination
        v-if="total > 0"
        class="pager"
        background
        layout="prev, pager, next, total"
        :total="total"
        :page-size="query.size"
        :current-page="query.page"
        @current-change="load"
      />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑公告' : '新增公告（保存后为草稿）'" width="600px">
      <el-form label-width="80px">
        <el-form-item label="标题" required>
          <el-input v-model="form.title" maxlength="100" show-word-limit placeholder="公告标题（1-100字）" />
        </el-form-item>
        <el-form-item label="内容" required>
          <el-input v-model="form.content" type="textarea" :rows="6" maxlength="2000" show-word-limit
            placeholder="公告内容（1-2000字）" />
        </el-form-item>
        <el-form-item label="置顶">
          <el-switch v-model="pinnedBool" active-text="置顶显示" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  adminPageAnnouncements,
  createAnnouncement,
  updateAnnouncement,
  changeAnnouncementStatus,
  deleteAnnouncement,
  formatDateTime,
  type AnnouncementEntity,
} from '@tutor-platform/frontend-common';

const loading = ref(false);
const saving = ref(false);
const list = ref<AnnouncementEntity[]>([]);
const total = ref(0);
const query = reactive({ page: 1, size: 10 });
const statusFilter = ref<number | ''>('');
const dialogVisible = ref(false);
const editing = ref<AnnouncementEntity | null>(null);
const form = reactive({ title: '', content: '', pinned: 0 });
const pinnedBool = ref(false);

onMounted(() => load(1));

async function load(page: number) {
  loading.value = true;
  try {
    query.page = page;
    const res = await adminPageAnnouncements({
      page: query.page,
      size: query.size,
      status: statusFilter.value === '' ? undefined : (statusFilter.value as number),
    });
    list.value = res.records;
    total.value = res.total;
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

function openEdit(row: AnnouncementEntity | null) {
  editing.value = row;
  if (row) {
    form.title = row.title;
    form.content = row.content;
    form.pinned = row.pinned;
    pinnedBool.value = row.pinned === 1;
  } else {
    form.title = '';
    form.content = '';
    form.pinned = 0;
    pinnedBool.value = false;
  }
  dialogVisible.value = true;
}

async function submit() {
  if (!form.title.trim() || !form.content.trim()) {
    ElMessage.warning('请填写标题和内容');
    return;
  }
  saving.value = true;
  try {
    const payload = { title: form.title.trim(), content: form.content.trim(), pinned: pinnedBool.value ? 1 : 0 };
    if (editing.value) {
      await updateAnnouncement(editing.value.id, payload);
      ElMessage.success('公告已更新');
    } else {
      await createAnnouncement(payload);
      ElMessage.success('公告已保存为草稿，请点击发布后学生可见');
    }
    dialogVisible.value = false;
    await load(editing.value ? query.page : 1);
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    saving.value = false;
  }
}

async function changeStatus(row: AnnouncementEntity, status: number) {
  try {
    await changeAnnouncementStatus(row.id, status);
    ElMessage.success(status === 1 ? '已发布' : '已下线为草稿');
    await load(query.page);
  } catch (e) {
    ElMessage.error((e as Error).message);
  }
}

async function remove(row: AnnouncementEntity) {
  try {
    await ElMessageBox.confirm(`确认删除公告「${row.title}」？删除后不可恢复。`, '删除公告', { type: 'warning' });
    await deleteAnnouncement(row.id);
    ElMessage.success('已删除');
    await load(query.page);
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}
.preview {
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
  color: #606266;
  font-size: 13px;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>