document.querySelectorAll('[data-delete-account]').forEach(form => {
  form.addEventListener('submit', event => {
    if (!window.confirm('Xóa vĩnh viễn tài khoản và dữ liệu đã liệt kê? Lịch sử và đối soát của các bên liên quan sẽ bị mất. Không thể khôi phục.')) event.preventDefault();
  });
});
