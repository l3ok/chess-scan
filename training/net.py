import torch, torch.nn as nn
from common import W, H, CLASSES

C1, C2, C3, FC = 16, 32, 64, 128
FLAT = C3 * (H // 8) * (W // 8 if W % 8 == 0 else W // 8)   # 36 -> 18 -> 9 -> 4 (floor), 48 -> 24 -> 12 -> 6


class Net(nn.Module):
    def __init__(self):
        super().__init__()
        def block(i, o): return nn.Sequential(nn.Conv2d(i, o, 3, padding=1, bias=False), nn.BatchNorm2d(o), nn.ReLU(inplace=True), nn.MaxPool2d(2))
        self.f = nn.Sequential(block(3, C1), block(C1, C2), block(C2, C3))
        self.fc1 = nn.Linear(C3 * 6 * 4, FC)
        self.drop = nn.Dropout(0.3)
        self.fc2 = nn.Linear(FC, CLASSES)

    def forward(self, x):
        x = self.f(x).flatten(1)
        return self.fc2(self.drop(torch.relu(self.fc1(x))))
